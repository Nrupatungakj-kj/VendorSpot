package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.config.VerificationProperties;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.security.JdbcUserDetailsService;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Risk-based vendor verification service backed by Spring {@link JdbcTemplate}
 * on the shared MySQL {@code vendor_profile} and {@code audit_log} tables.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class VendorVerificationService {

    private static final Set<String> AUTO_COMPUTED_FLAGS = Set.of(
            "MISSING_ID_NUMBER",
            "MISSING_PHOTO",
            "MISSING_LOCATION",
            "DUPLICATE_PHONE_CONFLICT",
            "DUPLICATE_ID_CONFLICT"
    );

    private final JdbcTemplate jdbcTemplate;
    private final VerificationProperties props;

    public VendorVerificationService(JdbcTemplate jdbcTemplate, VerificationProperties props) {
        this.jdbcTemplate = jdbcTemplate;
        this.props = props;
    }

    public record VerificationOutcome(long vendorId, String verification, String reviewState, List<String> riskFlags, int validVouches) {}

    public record VendorReviewSummary(
            long vendorId,
            String vendorCode,
            String fullName,
            String category,
            String verification,
            String reviewState,
            String riskFlags,
            int validVouches,
            LocalDateTime registeredAt
    ) {}

    @Transactional
    public VerificationOutcome evaluateVendor(long vendorId, Integer actorUserId, String triggerEvent) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT vp.vendor_id, vp.vendor_code, vp.phone, vp.category, vp.id_number,
                       vp.ward, vp.residential_address, vp.latitude, vp.longitude,
                       (vp.photo_data IS NOT NULL AND OCTET_LENGTH(vp.photo_data) > 0) AS has_photo,
                       vp.verification, vp.review_state, vp.risk_flags, vp.registered_by_user_id,
                       u.phone AS user_phone
                FROM vendor_profile vp
                JOIN users u ON u.user_id = vp.vendor_id
                WHERE vp.vendor_id = ?
                FOR UPDATE
                """,
                vendorId
        );
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Vendor profile not found: " + vendorId);
        }

        Map<String, Object> row = rows.get(0);
        String currentVerification = str(row.get("verification"));
        String currentReviewState = str(row.get("review_state"));
        String existingFlagsRaw = str(row.get("risk_flags"));
        int validVouches = countValidVouches(vendorId);

        // Guard: never auto-verify REJECTED, and never silently downgrade VERIFIED
        if ("REJECTED".equals(currentVerification) || "VERIFIED".equals(currentVerification)) {
            return new VerificationOutcome(vendorId, currentVerification, currentReviewState,
                    parseFlags(existingFlagsRaw), validVouches);
        }

        Set<String> flags = new LinkedHashSet<>();
        // Preserve any non-auto-computed manual risk flags until cleared by staff
        for (String f : parseFlags(existingFlagsRaw)) {
            if (!AUTO_COMPUTED_FLAGS.contains(f)) {
                flags.add(f);
            }
        }

        String idNumber = str(row.get("id_number"));
        boolean hasPhoto = toBool(row.get("has_photo"));
        String ward = str(row.get("ward"));
        String address = str(row.get("residential_address"));
        boolean hasGeo = row.get("latitude") != null && row.get("longitude") != null;

        if (props.isRequireIdNumber() && isBlank(idNumber)) {
            flags.add("MISSING_ID_NUMBER");
        }
        if (props.isRequirePhoto() && !hasPhoto) {
            flags.add("MISSING_PHOTO");
        }
        if (props.isRequireLocation() && isBlank(ward) && isBlank(address) && !hasGeo) {
            flags.add("MISSING_LOCATION");
        }

        String normPhone = JdbcUserDetailsService.normalizePhone(
                !isBlank(str(row.get("user_phone"))) ? str(row.get("user_phone")) : str(row.get("phone")));
        if (!isBlank(normPhone)) {
            Integer dupPhones = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*) FROM users
                    WHERE user_id <> ?
                      AND REPLACE(REPLACE(REPLACE(REPLACE(TRIM(phone),' ',''),'-',''),'(',''),')','') = ?
                    """,
                    Integer.class, vendorId, normPhone
            );
            Integer dupVpPhones = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*) FROM vendor_profile
                    WHERE vendor_id <> ?
                      AND REPLACE(REPLACE(REPLACE(REPLACE(TRIM(phone),' ',''),'-',''),'(',''),')','') = ?
                    """,
                    Integer.class, vendorId, normPhone
            );
            if ((dupPhones != null && dupPhones > 0) || (dupVpPhones != null && dupVpPhones > 0)) {
                flags.add("DUPLICATE_PHONE_CONFLICT");
            }
        }

        if (!isBlank(idNumber)) {
            Integer dupIds = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM vendor_profile WHERE vendor_id <> ? AND UPPER(TRIM(id_number)) = UPPER(TRIM(?))",
                    Integer.class, vendorId, idNumber
            );
            if (dupIds != null && dupIds > 0) {
                flags.add("DUPLICATE_ID_CONFLICT");
            }
        }

        String newVerification = "PENDING";
        String newReviewState = "NEW";
        String newFlagsStr = flags.isEmpty() ? null : String.join(",", flags);
        String reason = null;

        if (!flags.isEmpty()) {
            newReviewState = "FLAGGED_FOR_REVIEW";
            reason = "Flagged for staff review (" + triggerEvent + "): " + newFlagsStr;
        } else if (props.isAutoVerifyEnabled() && validVouches >= props.getMinPeerVouches()) {
            newVerification = "VERIFIED";
            newReviewState = "AUTO_VERIFIED";
            reason = "Auto-verified (" + triggerEvent + "): " + validVouches + " valid peer vouches and all checks passed.";
        } else if (props.isAllowAssistedDirectVerify() && row.get("registered_by_user_id") != null) {
            long staffId = ((Number) row.get("registered_by_user_id")).longValue();
            if (hasStaffVerificationAuthority(staffId)) {
                newVerification = "VERIFIED";
                newReviewState = "STAFF_VERIFIED";
                reason = "Assisted registration verified by authorized staff #" + staffId;
            }
        }

        jdbcTemplate.update(
                """
                UPDATE vendor_profile
                SET verification = ?,
                    review_state = ?,
                    risk_flags = ?,
                    verified_at = CASE WHEN ? = 'VERIFIED' THEN NOW() ELSE verified_at END,
                    verification_notes = CASE WHEN ? IS NOT NULL THEN ? ELSE verification_notes END
                WHERE vendor_id = ?
                """,
                newVerification, newReviewState, newFlagsStr, newVerification, reason, reason, vendorId
        );

        boolean stateChanged = !newVerification.equals(currentVerification)
                || !newReviewState.equals(currentReviewState)
                || !java.util.Objects.equals(newFlagsStr, existingFlagsRaw);

        if (stateChanged && reason != null) {
            writeAudit(
                    "VENDOR_VERIFICATION",
                    vendorId,
                    currentVerification,
                    newVerification,
                    actorUserId,
                    reason,
                    "review=" + currentReviewState + (existingFlagsRaw != null ? ";flags=" + existingFlagsRaw : ""),
                    "review=" + newReviewState + (newFlagsStr != null ? ";flags=" + newFlagsStr : ";vouches=" + validVouches)
            );
        }

        return new VerificationOutcome(vendorId, newVerification, newReviewState, List.copyOf(flags), validVouches);
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'INSPECTOR')")
    @Transactional
    public void staffApprove(long vendorId, long staffUserId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("A review note or reason is required to approve verification.");
        }
        String cleanReason = reason.trim();

        Map<String, Object> row = lockVendorForStaff(vendorId);
        String oldStatus = str(row.get("verification"));
        String oldReview = str(row.get("review_state"));

        if ("REJECTED".equals(oldStatus)) {
            throw new BusinessRuleException("Rejected vendor cannot be approved through ordinary verification review.");
        }
        if ("VERIFIED".equals(oldStatus)) {
            throw new BusinessRuleException("Vendor is already verified.");
        }

        jdbcTemplate.update(
                """
                UPDATE vendor_profile
                SET verification = 'VERIFIED',
                    review_state = 'STAFF_VERIFIED',
                    risk_flags = NULL,
                    verified_by_user_id = ?,
                    verified_at = NOW(),
                    verification_notes = ?
                WHERE vendor_id = ?
                """,
                staffUserId, cleanReason, vendorId
        );

        writeAudit("VENDOR_VERIFICATION", vendorId, oldStatus, "VERIFIED", (int) staffUserId,
                cleanReason, "review=" + oldReview, "review=STAFF_VERIFIED");
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'INSPECTOR')")
    @Transactional
    public void staffReject(long vendorId, long staffUserId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("A review note or reason is required to reject verification.");
        }
        String cleanReason = reason.trim();

        Map<String, Object> row = lockVendorForStaff(vendorId);
        String oldStatus = str(row.get("verification"));
        String oldReview = str(row.get("review_state"));

        if ("REJECTED".equals(oldStatus)) {
            throw new BusinessRuleException("Vendor is already rejected.");
        }
        if ("VERIFIED".equals(oldStatus)) {
            throw new BusinessRuleException("Already verified vendors require an exceptional reversal workflow.");
        }

        jdbcTemplate.update(
                """
                UPDATE vendor_profile
                SET verification = 'REJECTED',
                    review_state = 'STAFF_REJECTED',
                    verified_by_user_id = ?,
                    verified_at = NOW(),
                    verification_notes = ?
                WHERE vendor_id = ?
                """,
                staffUserId, cleanReason, vendorId
        );

        writeAudit("VENDOR_VERIFICATION", vendorId, oldStatus, "REJECTED", (int) staffUserId,
                cleanReason, "review=" + oldReview, "review=STAFF_REJECTED");
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'INSPECTOR')")
    public List<VendorReviewSummary> listPendingAndFlaggedVendors() {
        return jdbcTemplate.query(
                """
                SELECT vp.vendor_id, vp.vendor_code, u.full_name, vp.category,
                       vp.verification, vp.review_state, vp.risk_flags, vp.registered_at,
                       (SELECT COUNT(DISTINCT vv.voucher_vendor_id)
                        FROM vendor_vouches vv
                        JOIN vendor_profile vpr ON vpr.vendor_id = vv.voucher_vendor_id
                        WHERE vv.target_vendor_id = vp.vendor_id
                          AND vv.voucher_vendor_id <> vp.vendor_id
                          AND vpr.verification = 'VERIFIED') AS valid_vouches
                FROM vendor_profile vp
                JOIN users u ON u.user_id = vp.vendor_id
                WHERE vp.verification = 'PENDING' OR vp.review_state = 'FLAGGED_FOR_REVIEW'
                ORDER BY (vp.review_state = 'FLAGGED_FOR_REVIEW') DESC, vp.vendor_id DESC
                """,
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("registered_at");
                    return new VendorReviewSummary(
                            rs.getLong("vendor_id"),
                            rs.getString("vendor_code"),
                            rs.getString("full_name"),
                            rs.getString("category"),
                            rs.getString("verification"),
                            rs.getString("review_state"),
                            rs.getString("risk_flags"),
                            rs.getInt("valid_vouches"),
                            ts != null ? ts.toLocalDateTime() : null
                    );
                }
        );
    }

    public int countValidVouches(long targetVendorId) {
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(DISTINCT vv.voucher_vendor_id)
                FROM vendor_vouches vv
                JOIN vendor_profile vp ON vp.vendor_id = vv.voucher_vendor_id
                WHERE vv.target_vendor_id = ?
                  AND vv.voucher_vendor_id <> ?
                  AND vp.verification = 'VERIFIED'
                """,
                Integer.class, targetVendorId, targetVendorId
        );
        return count != null ? count : 0;
    }

    public void writeAudit(String entityType, long entityId, String oldStatus, String newStatus,
                           Integer actorId, String reason, String oldDetail, String newDetail) {
        jdbcTemplate.update(
                """
                INSERT INTO audit_log (entity_type, entity_id, old_status, new_status, actor_id, reason, old_detail, new_detail)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                entityType, entityId, oldStatus, newStatus, actorId, reason, oldDetail, newDetail
        );
    }

    private Map<String, Object> lockVendorForStaff(long vendorId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT vendor_id, verification, review_state FROM vendor_profile WHERE vendor_id = ? FOR UPDATE",
                vendorId
        );
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Vendor profile not found: " + vendorId);
        }
        return rows.get(0);
    }

    private boolean hasStaffVerificationAuthority(long userId) {
        List<String> explicit = jdbcTemplate.queryForList(
                "SELECT authority FROM user_role_assignments WHERE user_id = ?",
                String.class, userId
        );
        if (!explicit.isEmpty()) {
            return explicit.contains("ADMIN") || explicit.contains("INSPECTOR");
        }
        List<String> legacy = jdbcTemplate.queryForList(
                "SELECT role FROM users WHERE user_id = ?", String.class, userId);
        return !legacy.isEmpty() && "ADMIN".equals(legacy.get(0));
    }

    private static List<String> parseFlags(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : raw.split(",")) {
            if (!part.isBlank()) out.add(part.trim());
        }
        return out;
    }

    private static String str(Object o) {
        return o != null ? o.toString() : null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static boolean toBool(Object o) {
        if (o instanceof Boolean b) return b;
        if (o instanceof Number n) return n.intValue() != 0;
        return false;
    }
}
