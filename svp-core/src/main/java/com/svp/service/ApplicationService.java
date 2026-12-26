
package com.svp.service;

import com.svp.model.EligibilityResult;
import com.svp.dao.ApplicationDao;
import com.svp.dao.AuditDao;
import com.svp.model.ApplicationSubmissionResult;
import com.svp.model.Choice;
import com.svp.model.EligibilityResult;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ApplicationService {

    public static final int MAX_STALL_DETAILS_LENGTH = 500;
    public static final int MAX_DOCUMENT_BYTES = 5 * 1024 * 1024;
    private static final int MAX_FILENAME_LENGTH = 255;
    private static final int MAX_CONTENT_TYPE_LENGTH = 100;
    private static final Set<String> ALLOWED_DOC_EXTENSIONS = Set.of("pdf", "jpg", "jpeg", "png", "txt");
    private static final Set<String> ALLOWED_DOC_MIME_TYPES = Set.of(
            "application/pdf",
            "image/jpeg",
            "image/png",
            "text/plain",
            "application/octet-stream"
    );

    private ApplicationService() { }

    /**
     * Submits an application and its audit record in one database transaction.
     */
    public static ApplicationSubmissionResult submit(
            int vendorId,
            int windowId,
            Integer preferredZoneId,
            List<Choice> choices) throws SQLException {
        return submit(vendorId, windowId, preferredZoneId, choices, null, null, null, null);
    }

    /**
     * Submits an application, ranked choices, optional stall details and supporting
     * document, and its audit record in one atomic database transaction.
     */
    public static ApplicationSubmissionResult submit(
            int vendorId,
            int windowId,
            Integer preferredZoneId,
            List<Choice> choices,
            String stallDetails,
            String docName,
            String docContentType,
            byte[] docData) throws SQLException {

        if (choices == null || choices.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one slot preference is required."
            );
        }

        String cleanStallDetails = validateStallDetails(stallDetails);
        ValidatedDocument validatedDoc = validateDocument(docName, docContentType, docData);

        try (Connection c = Db.get()) {

            c.setAutoCommit(false);

            try {
                // 1. Check eligibility
                EligibilityResult eligibility =
                        EligibilityService.check(c, vendorId, windowId);

                if (!eligibility.eligible()) {
                    c.rollback();

                    return new ApplicationSubmissionResult(
                            null, eligibility
                    );
                }

                // 2. Save application and preferences
                long appId = ApplicationDao.create(
                        c,
                        vendorId,
                        windowId,
                        preferredZoneId,
                        choices
                );

                // 2b. Persist optional stall details and document atomically
                if (cleanStallDetails != null || validatedDoc != null) {
                    ApplicationDao.updateSubmissionDetails(
                            c,
                            appId,
                            cleanStallDetails,
                            validatedDoc != null ? validatedDoc.fileName() : null,
                            validatedDoc != null ? validatedDoc.contentType() : null,
                            validatedDoc != null ? validatedDoc.bytes() : null
                    );
                }

                // 3. Record audit history
                AuditDao.log(
                        c,
                        "APPLICATION",
                        appId,
                        null,
                        "SUBMITTED",
                        vendorId,
                        "Vendor submitted an application."
                );

                // 4. Commit both operations
                c.commit();

                return new ApplicationSubmissionResult(
                        appId,
                        EligibilityResult.success()
                );

                        } catch (SQLException e) {

                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                // Handle a duplicate application caused by
                // simultaneous submission requests.
                if (Db.isDuplicateKey(e)) {

                    try (Connection checkConnection = Db.get()) {

                        if (ApplicationDao.hasApplication(
                                checkConnection, vendorId, windowId)) {

                            return new ApplicationSubmissionResult(
                                    null,
                                    EligibilityResult.rejected(
                                            "DUPLICATE_APPLICATION",
                                            "Vendor has already applied for this window."
                                    )
                            );
                        }
                    }
                }

                throw e;

            } catch (RuntimeException e) {

                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                throw e;
            }
        }
    }

    private record ValidatedDocument(String fileName, String contentType, byte[] bytes) {}

    private static String validateStallDetails(String stallDetails) {
        if (stallDetails == null || stallDetails.isBlank()) {
            return null;
        }
        String trimmed = stallDetails.trim();
        if (trimmed.length() > MAX_STALL_DETAILS_LENGTH) {
            throw new IllegalArgumentException(
                    "Stall details must not exceed " + MAX_STALL_DETAILS_LENGTH + " characters.");
        }
        return trimmed;
    }

    private static ValidatedDocument validateDocument(String rawName, String rawContentType, byte[] docData) {
        if (docData == null || docData.length == 0) {
            return null;
        }
        if (docData.length > MAX_DOCUMENT_BYTES) {
            throw new IllegalArgumentException("Supporting document exceeds maximum size of 5 MB.");
        }

        String safeName = sanitizeFilename(rawName);
        String ext = extractExtension(safeName);
        if (!ALLOWED_DOC_EXTENSIONS.contains(ext)) {
            throw new IllegalArgumentException(
                    "Unsupported file type. Allowed formats: PDF, JPG, JPEG, PNG, TXT.");
        }
        if (!matchesMagicBytes(ext, docData)) {
            throw new IllegalArgumentException(
                    "Document contents do not match the declared ." + ext + " file extension.");
        }

        String canonicalMime = canonicalMimeForExtension(ext);
        String finalMime = canonicalMime;
        if (rawContentType != null && !rawContentType.isBlank()) {
            String normalized = rawContentType.trim().toLowerCase(Locale.ROOT);
            int semi = normalized.indexOf(';');
            if (semi > 0) {
                normalized = normalized.substring(0, semi).trim();
            }
            if (!ALLOWED_DOC_MIME_TYPES.contains(normalized) || normalized.length() > MAX_CONTENT_TYPE_LENGTH) {
                throw new IllegalArgumentException("Unsupported document content type: " + rawContentType);
            }
            if (!"application/octet-stream".equals(normalized) && !isMimeCompatibleWithExtension(ext, normalized)) {
                throw new IllegalArgumentException("Document content type does not match ." + ext + " extension.");
            }
            finalMime = "application/octet-stream".equals(normalized) ? canonicalMime : normalized;
        }

        return new ValidatedDocument(safeName, finalMime, docData);
    }

    private static String sanitizeFilename(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new IllegalArgumentException("Document filename is required when uploading a file.");
        }
        if (rawName.contains("..") || rawName.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid document filename.");
        }
        String name = rawName.replace('\\', '/');
        int lastSlash = name.lastIndexOf('/');
        if (lastSlash >= 0) {
            name = name.substring(lastSlash + 1);
        }
        name = name.trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Invalid document filename.");
        }
        if (name.length() > MAX_FILENAME_LENGTH) {
            throw new IllegalArgumentException("Document filename must not exceed 255 characters.");
        }
        return name;
    }

    private static String extractExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        if (lastDot < 0 || lastDot == filename.length() - 1) {
            return "";
        }
        return filename.substring(lastDot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean matchesMagicBytes(String ext, byte[] bytes) {
        return switch (ext) {
            case "pdf" -> bytes.length >= 5
                    && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-';
            case "png" -> bytes.length >= 4
                    && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
            case "jpg", "jpeg" -> bytes.length >= 3
                    && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            case "txt" -> {
                for (byte b : bytes) {
                    if (b == 0) yield false;
                }
                yield true;
            }
            default -> false;
        };
    }

    private static String canonicalMimeForExtension(String ext) {
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "txt" -> "text/plain";
            default -> "application/octet-stream";
        };
    }

    private static boolean isMimeCompatibleWithExtension(String ext, String mime) {
        return switch (ext) {
            case "pdf" -> "application/pdf".equals(mime);
            case "png" -> "image/png".equals(mime);
            case "jpg", "jpeg" -> "image/jpeg".equals(mime);
            case "txt" -> "text/plain".equals(mime);
            default -> false;
        };
    }
}
