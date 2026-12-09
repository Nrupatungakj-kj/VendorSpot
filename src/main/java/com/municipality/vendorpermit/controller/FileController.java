package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.entity.PermitApplication;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.PermitService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/files")
public class FileController {

    private final PermitService permitService;

    public FileController(PermitService permitService) {
        this.permitService = permitService;
    }

    @GetMapping("/applications/{appId}")
    public ResponseEntity<byte[]> downloadApplicationDocument(
            @PathVariable Long appId,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        PermitApplication application = permitService.getApplicationById(appId);

        boolean isAdmin = currentUser.getRole() == Role.ADMIN;
        boolean isOwner = application.getVendor().getUser().getId().equals(currentUser.getUserId());
        if (!isAdmin && !isOwner) {
            throw new AccessDeniedException("You are not authorized to access this document.");
        }

        if (!application.hasDocument()) {
            throw new ResourceNotFoundException("No supporting document was uploaded with this application.");
        }

        String filename = (application.getDocumentOriginalName() != null
                ? application.getDocumentOriginalName() : "document").replace("\"", "");
        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        try {
            if (application.getDocumentContentType() != null) {
                mediaType = MediaType.parseMediaType(application.getDocumentContentType());
            }
        } catch (Exception ignored) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }

        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(application.getDocumentData());
    }
}
