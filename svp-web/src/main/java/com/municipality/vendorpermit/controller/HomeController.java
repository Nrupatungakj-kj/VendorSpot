package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.CategoryDemandReaderService;
import com.municipality.vendorpermit.service.JdbcAllocationQueryService;
import com.municipality.vendorpermit.service.JdbcCertificateAdapterService;
import com.municipality.vendorpermit.service.JdbcReportQueryService;
import com.municipality.vendorpermit.service.MarketOpportunityService;
import com.municipality.vendorpermit.service.MicrozoneService;
import com.svp.model.Shift;
import com.svp.model.SlotView;
import com.municipality.vendorpermit.service.PdfCertificateService;
import com.municipality.vendorpermit.service.PermitService;
import com.municipality.vendorpermit.service.PermitTokenService;
import com.municipality.vendorpermit.service.ReportService;
import org.springframework.beans.factory.ObjectProvider;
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
    private final ObjectProvider<JdbcCertificateAdapterService> certAdapterProvider;
    private final ObjectProvider<JdbcReportQueryService> reportQueryProvider;
    private final ObjectProvider<JdbcAllocationQueryService> allocationQueryProvider;
    private final ObjectProvider<PermitTokenService> permitTokenProvider;
    private final ObjectProvider<MarketOpportunityService> marketOpportunityProvider;
    private final ObjectProvider<CategoryDemandReaderService> categoryDemandProvider;
    private final String publicBaseUrl;

    public HomeController(AuthService authService,
                          MicrozoneService microzoneService,
                          ReportService reportService,
                          PermitService permitService,
                          PdfCertificateService pdfCertificateService,
                          ObjectProvider<JdbcCertificateAdapterService> certAdapterProvider,
                          ObjectProvider<JdbcReportQueryService> reportQueryProvider,
                          ObjectProvider<JdbcAllocationQueryService> allocationQueryProvider,
                          ObjectProvider<PermitTokenService> permitTokenProvider,
                          ObjectProvider<MarketOpportunityService> marketOpportunityProvider,
                          ObjectProvider<CategoryDemandReaderService> categoryDemandProvider,
                          @Value("${app.public-base-url:}") String publicBaseUrl) {
        this.authService = authService;
        this.microzoneService = microzoneService;
        this.reportService = reportService;
        this.permitService = permitService;
        this.pdfCertificateService = pdfCertificateService;
        this.certAdapterProvider = certAdapterProvider;
        this.reportQueryProvider = reportQueryProvider;
        this.allocationQueryProvider = allocationQueryProvider;
        this.permitTokenProvider = permitTokenProvider;
        this.marketOpportunityProvider = marketOpportunityProvider;
        this.categoryDemandProvider = categoryDemandProvider;
        this.publicBaseUrl = publicBaseUrl;
    }

    @GetMapping("/")
    public String home(Model model) throws java.sql.SQLException {
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (rqs != null) {
            model.addAttribute("mysqlMode", true);
            model.addAttribute("stats", rqs.getAdminDashboardStats());
            model.addAttribute("zones", rqs.findAllActiveZones());
            model.addAttribute("occupancyMap", rqs.getOccupancyMap());
            return "index";
        }
        model.addAttribute("stats", reportService.getAdminDashboardStats());
        model.addAttribute("zones", microzoneService.findAllActive());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "index";
    }

    @GetMapping("/zones")
    public String publicZones(Model model) throws java.sql.SQLException {
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (rqs != null) {
            model.addAttribute("mysqlMode", true);
            model.addAttribute("zones", rqs.findAllZones());
            model.addAttribute("occupancyMap", rqs.getOccupancyMap());
            return "zones";
        }
        model.addAttribute("zones", microzoneService.findAll());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "zones";
    }

    @GetMapping("/zones/map")
    public String publicZonesMap(@RequestParam(value = "zoneId", required = false) Long zoneId,
                                 @RequestParam(value = "shift", defaultValue = "MORNING") String shiftParam,
                                 Model model) throws java.sql.SQLException {
        JdbcAllocationQueryService aqs = allocationQueryProvider.getIfAvailable();
        if (aqs != null) {
            String selectedShift = "EVENING".equalsIgnoreCase(shiftParam) ? "EVENING" : "MORNING";
            var zones = aqs.listZonesWithCategories();
            JdbcAllocationQueryService.ZoneSummary selectedZone = null;
            if (zoneId != null) {
                selectedZone = zones.stream()
                        .filter(z -> z.zoneId() == zoneId.intValue())
                        .findFirst().orElse(null);
            }
            if (selectedZone == null) {
                selectedZone = zones.stream()
                        .filter(z -> z.latitude() != null && z.longitude() != null)
                        .findFirst().orElse(zones.isEmpty() ? null : zones.get(0));
            }
            List<SlotView> morningSlots = aqs.listSlots(null, Shift.MORNING);
            List<SlotView> eveningSlots = aqs.listSlots(null, Shift.EVENING);

            java.util.Map<Integer, List<String>> restrictedSlotsByZone = new java.util.LinkedHashMap<>();
            for (var z : zones) {
                if (!z.vendingAllowed()) {
                    restrictedSlotsByZone.put(z.zoneId(), aqs.listRestrictedZoneSlotNos(z.zoneId()));
                }
            }

            java.util.Map<String, MarketOpportunityService.OpportunityAssessment> opportunityByZoneShift = new java.util.LinkedHashMap<>();
            MarketOpportunityService mos = marketOpportunityProvider.getIfAvailable();
            if (mos != null) {
                for (var z : zones) {
                    for (Shift sh : Shift.values()) {
                        try {
                            opportunityByZoneShift.put(z.zoneId() + ":" + sh.name(), mos.evaluateZoneShift(z.zoneId(), sh));
                        } catch (Exception ignored) {
                            // Advisory insights must never break the map
                        }
                    }
                }
            }

            java.util.Map<String, List<CategoryDemandReaderService.CategoryDemandEntry>> categoryDemandByZoneShift = java.util.Collections.emptyMap();
            CategoryDemandReaderService cds = categoryDemandProvider.getIfAvailable();
            if (cds != null) {
                try {
                    categoryDemandByZoneShift = cds.loadAllGroupedByZoneShift();
                } catch (Exception ignored) {
                    categoryDemandByZoneShift = java.util.Collections.emptyMap();
                }
            }

            String selectedKey = selectedZone != null ? (selectedZone.zoneId() + ":" + selectedShift) : "";
            JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
            model.addAttribute("mysqlMode", true);
            model.addAttribute("zones", zones);
            model.addAttribute("selectedZone", selectedZone);
            model.addAttribute("selectedShift", selectedShift);
            model.addAttribute("morningSlots", morningSlots);
            model.addAttribute("eveningSlots", eveningSlots);
            model.addAttribute("restrictedSlotsByZone", restrictedSlotsByZone);
            model.addAttribute("opportunityByZoneShift", opportunityByZoneShift);
            model.addAttribute("selectedOpportunity", opportunityByZoneShift.get(selectedKey));
            model.addAttribute("categoryDemandByZoneShift", categoryDemandByZoneShift);
            model.addAttribute("selectedCategoryDemands", categoryDemandByZoneShift.getOrDefault(selectedKey, List.of()));
            if (rqs != null) {
                model.addAttribute("occupancyMap", rqs.getOccupancyMap());
            }
            return "zones-map";
        }

        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        List<Microzone> zones = (rqs != null) ? rqs.findAllZones() : microzoneService.findAll();
        Microzone selectedZone = null;
        if (zoneId != null) {
            selectedZone = zones.stream().filter(z -> z.getId().equals(zoneId)).findFirst().orElse(null);
        }
        if (selectedZone == null) {
            selectedZone = zones.stream().filter(Microzone::hasCoordinates).findFirst().orElse(null);
        }

        if (rqs != null) {
            model.addAttribute("mysqlMode", true);
        }
        model.addAttribute("zones", zones);
        model.addAttribute("selectedZone", selectedZone);
        model.addAttribute("occupancyMap", (rqs != null) ? rqs.getOccupancyMap() : microzoneService.getOccupancyMap());
        return "zones-map";
    }

    @GetMapping("/offline")
    public String offline() {
        return "offline";
    }

    @GetMapping(value = "/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> health() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store, no-cache, must-revalidate, max-age=0")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.EXPIRES, "0")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"ok\"}");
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

    @GetMapping({"/verify", "/verify/"})
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NOT_FOUND)
    public String publicVerifyRoot(Model model) {
        model.addAttribute("status", 404);
        model.addAttribute("errorTitle", "Verification Token Required");
        model.addAttribute("errorMessage", "Please scan a valid permit QR code or use a verification link to check a permit.");
        return "error/404";
    }

    @GetMapping("/verify/p/{token}")
    public String publicVerifyPermitByToken(@PathVariable String token, Model model) throws java.sql.SQLException {
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        PermitTokenService pts = permitTokenProvider.getIfAvailable();
        if (ca != null && pts != null) {
            var data = ca.loadVerifyViewByToken(token, pts);
            model.addAttribute("vendor", data.vendor());
            model.addAttribute("activePermit", data.activePermit());
            model.addAttribute("latestPermit", data.latestPermit());
            model.addAttribute("verificationBadge", data.verificationBadge());
            model.addAttribute("vouchCount", data.vouchCount());
            return "verify";
        }
        model.addAttribute("verificationBadge", "INVALID_TOKEN");
        return "verify";
    }

    @GetMapping("/verify/{vendorCode}")
    public String publicVerifyVendor(@PathVariable String vendorCode,
                                     @AuthenticationPrincipal CustomUserDetails currentUser,
                                     Model model) throws java.sql.SQLException {
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (ca != null) {
            boolean isStaff = currentUser != null
                    && (currentUser.getRole() == Role.ADMIN || currentUser.getRole() == Role.INSPECTOR);
            if (!isStaff) {
                if (currentUser == null || currentUser.getRole() != Role.VENDOR) {
                    model.addAttribute("verificationBadge", "INVALID_TOKEN");
                    return "verify";
                }
                Vendor self = ca.loadVendorByUserId(currentUser.getUserId());
                if (!self.getVendorCode().equalsIgnoreCase(vendorCode)) {
                    model.addAttribute("verificationBadge", "INVALID_TOKEN");
                    return "verify";
                }
            }
            var data = ca.loadVerifyView(vendorCode);
            model.addAttribute("vendor", data.vendor());
            model.addAttribute("activePermit", data.activePermit());
            model.addAttribute("latestPermit", data.latestPermit());
            model.addAttribute("verificationBadge", data.verificationBadge());
            model.addAttribute("vouchCount", data.vouchCount());
            return "verify";
        }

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
    public ResponseEntity<byte[]> vendorPhoto(@PathVariable String vendorCode) throws java.sql.SQLException {
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (ca != null) {
            var photo = ca.loadVendorPhoto(vendorCode);
            if (photo == null) {
                return ResponseEntity.notFound().build();
            }
            MediaType mediaType = MediaType.IMAGE_JPEG;
            try {
                if (photo.contentType() != null) {
                    mediaType = MediaType.parseMediaType(photo.contentType());
                }
            } catch (Exception ignored) {
                mediaType = MediaType.IMAGE_JPEG;
            }
            return ResponseEntity.ok().contentType(mediaType).body(photo.data());
        }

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
            @AuthenticationPrincipal CustomUserDetails currentUser) throws java.sql.SQLException {
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (ca != null) {
            Vendor vendor = ca.loadVendorByCode(vendorCode, true);
            boolean isStaff = currentUser.getRole() == Role.ADMIN || currentUser.getRole() == Role.INSPECTOR;
            boolean isOwner = vendor.getUser().getId().equals(currentUser.getUserId());
            if (!isStaff && !isOwner) {
                throw new AccessDeniedException("You are not authorized to download this certificate.");
            }
            try {
                Permit activePermit = ca.requireActivePermitForCertificate(vendor.getId(), vendor);
                PermitTokenService pts = permitTokenProvider.getIfAvailable();
                String verifyUrl = (pts != null)
                        ? buildVerifyPermitUrl(pts.ensureTokenForPermit(activePermit.getId()))
                        : buildVerifyUrl(vendor.getVendorCode());
                byte[] pdfBytes = pdfCertificateService.generateCertificatePdf(vendor, activePermit, verifyUrl);
                String filename = "Vendor-Certificate-" + vendor.getVendorCode() + ".pdf";
                return ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_PDF)
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                        .body(pdfBytes);
            } catch (com.municipality.vendorpermit.exception.BusinessRuleException ex) {
                return ResponseEntity.badRequest()
                        .contentType(MediaType.TEXT_PLAIN)
                        .body(ex.getMessage().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }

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

    private String buildVerifyPermitUrl(String token) {
        if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
            String base = publicBaseUrl.endsWith("/")
                    ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1)
                    : publicBaseUrl;
            return base + "/verify/p/" + token;
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/verify/p/{token}")
                .buildAndExpand(token)
                .toUriString();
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
