package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.exception.BusinessRuleException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Set;

@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_DOC_EXTENSIONS = Set.of("pdf", "jpg", "jpeg", "png", "txt");
    private static final Set<String> ALLOWED_IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");

    public byte[] readDocumentBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return null;
        }
        String originalName = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "document");
        String extension = extractExtension(originalName);
        if (!ALLOWED_DOC_EXTENSIONS.contains(extension)) {
            throw new BusinessRuleException("Unsupported file type. Allowed formats: PDF, JPG, JPEG, PNG, TXT.");
        }
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read uploaded document.", ex);
        }
    }

    public byte[] readPhotoBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return null;
        }
        String originalName = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "photo.jpg");
        String extension = extractExtension(originalName);
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(extension)) {
            throw new BusinessRuleException("Unsupported photo format. Please upload JPG, PNG, or WEBP.");
        }
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read uploaded photo.", ex);
        }
    }

    public String extractContentType(MultipartFile file, String fallback) {
        if (file != null && file.getContentType() != null && !file.getContentType().isBlank()) {
            return file.getContentType();
        }
        return fallback;
    }

    private String extractExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        if (lastDot < 0 || lastDot == filename.length() - 1) {
            return "";
        }
        return filename.substring(lastDot + 1).toLowerCase();
    }
}
