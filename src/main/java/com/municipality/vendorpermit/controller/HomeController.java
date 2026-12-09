package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.MicrozoneService;
import com.municipality.vendorpermit.service.PdfCertificateService;
import com.municipality.vendorpermit.service.PermitService;
import com.municipality.vendorpermit.service.ReportService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;

@Controller
public class HomeController {

    private final AuthService authService;
    private final MicrozoneService microzoneService;
    private final ReportService reportService;
    private final PermitService permitService;
    private final PdfCertificateService pdfCertificateService;
    private final String publicBaseUrl;

    public HomeController(AuthService authService,
                          MicrozoneService microzoneService,
                          ReportService reportService,
                          PermitService permitService,
                          PdfCertificateService pdfCertificateService,
                          @Value("${app.public-base-url:}") String publicBaseUrl) {
        this.authService = authService;
        this.microzoneService = microzoneService;
        this.reportService = reportService;
        this.permitService = permitService;
        this.pdfCertificateService = pdfCertificateService;
        this.publicBaseUrl = publicBaseUrl;
    }

    @GetMapping("/")
    public String home(Model model) {
        model.addAttribute("stats", reportService.getAdminDashboardStats());
        model.addAttribute("zones", microzoneService.findAllActive());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "index";
    }

    @GetMapping("/zones")
    public String publicZones(Model model) {
        model.addAttribute("zones", microzoneService.findAll());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "zones";
    }

    @GetMapping("/zones/map")
    public String publicZonesMap(@RequestParam(value = "zoneId", required = false) Long zoneId, Model model) {
        List<Microzone> zones = microzoneService.findAll();
        Microzone selectedZone = null;
        if (zoneId != null) {
            selectedZone = zones.stream().filter(z -> z.getId().equals(zoneId)).findFirst().orElse(null);
        }
        if (selectedZone == null) {
            selectedZone = zones.stream().filter(Microzone::hasCoordinates).findFirst().orElse(null);
        }

        model.addAttribute("zones", zones);
        model.addAttribute("selectedZone", selectedZone);
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "zones-map";
    }

    @GetMapping("/login")
    public String login() {
        return "auth/login";
    }

    @GetMapping("/dashboard")
    public String redirectDashboard(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return "redirect:/login";
        }
        Role role = userDetails.getRole();
        if (role == Role.ADMIN) {
            return "redirect:/admin/dashboard";
        } else if (role == Role.INSPECTOR) {
            return "redirect:/inspector/dashboard";
        } else if (role == Role.VOLUNTEER) {
            return "redirect:/assisted/register";
        }
        return "redirect:/vendor/dashboard";
    }

    @GetMapping("/verify/{vendorCode}")
    public String publicVerifyVendor(@PathVariable String vendorCode, Model model) {
        Vendor vendor = authService.getVendorByCode(vendorCode);
        List<Permit> permits = permitService.getPermitsForVendor(vendor.getId());
        Permit latestPermit = permits.isEmpty() ? null : permits.get(0);
        Permit activePermit = permitService.getActivePermitForVendor(vendor.getId()).orElse(null);

        String verificationBadge;
        if (!vendor.getUser().isEnabled()) {
            verificationBadge = "SUSPENDED";
        } else if (activePermit != null && activePermit.isCurrentlyValid()) {
            verificationBadge = "VALID";
        } else if (latestPermit != null && "EXPIRED".equals(latestPermit.getStatus().name())) {
            verificationBadge = "EXPIRED";
        } else if (latestPermit != null && "REVOKED".equals(latestPermit.getStatus().name())) {
            verificationBadge = "SUSPENDED";
        } else {
            verificationBadge = "NO_PERMIT";
        }

        model.addAttribute("vendor", vendor);
        model.addAttribute("activePermit", activePermit);
        model.addAttribute("latestPermit", latestPermit);
        model.addAttribute("verificationBadge", verificationBadge);
        model.addAttribute("vouchCount", authService.getVouchCount(vendor.getId()));
        return "verify";
    }

    @GetMapping("/verify/{vendorCode}/photo")
    public ResponseEntity<byte[]> vendorPhoto(@PathVariable String vendorCode) {
        Vendor vendor = authService.getVendorByCode(vendorCode);
        if (!vendor.hasPhoto()) {
            return ResponseEntity.notFound().build();
        }
        MediaType mediaType = MediaType.IMAGE_JPEG;
        try {
            if (vendor.getPhotoContentType() != null) {
                mediaType = MediaType.parseMediaType(vendor.getPhotoContentType());
            }
        } catch (Exception ignored) {
            mediaType = MediaType.IMAGE_JPEG;
        }
        return ResponseEntity.ok()
                .contentType(mediaType)
                .body(vendor.getPhotoData());
    }

    @GetMapping("/permits/certificate/{vendorCode}")
    public ResponseEntity<byte[]> downloadCertificatePdf(
            @PathVariable String vendorCode,
            @AuthenticationPrincipal CustomUserDetails currentUser) {
        Vendor vendor = authService.getVendorByCode(vendorCode);

        boolean isStaff = currentUser.getRole() == Role.ADMIN || currentUser.getRole() == Role.INSPECTOR;
        boolean isOwner = vendor.getUser().getId().equals(currentUser.getUserId());
        if (!isStaff && !isOwner) {
            throw new AccessDeniedException("You are not authorized to download this certificate.");
        }

        Permit activePermit = permitService.getActivePermitForVendor(vendor.getId()).orElse(null);
        String verifyUrl = buildVerifyUrl(vendor.getVendorCode());
        byte[] pdfBytes = pdfCertificateService.generateCertificatePdf(vendor, activePermit, verifyUrl);

        String filename = "Vendor-Certificate-" + vendor.getVendorCode() + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(pdfBytes);
    }

    @GetMapping("/error/403")
    public String accessDenied(Model model) {
        model.addAttribute("status", 403);
        model.addAttribute("errorTitle", "Access Denied");
        model.addAttribute("errorMessage", "You do not have the required role to view this page.");
        return "error/403";
    }

    private String buildVerifyUrl(String vendorCode) {
        if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
            String base = publicBaseUrl.endsWith("/")
                    ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1)
                    : publicBaseUrl;
            return base + "/verify/" + vendorCode;
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/verify/{vendorCode}")
                .buildAndExpand(vendorCode)
                .toUriString();
    }
}
