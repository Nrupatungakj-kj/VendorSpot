package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.dto.ComplaintFormDto;
import com.municipality.vendorpermit.dto.PermitApplicationDto;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.ComplaintType;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.ComplaintService;
import com.municipality.vendorpermit.service.InspectionService;
import com.municipality.vendorpermit.service.JdbcAllocationQueryService;
import com.municipality.vendorpermit.service.JdbcCertificateAdapterService;
import com.municipality.vendorpermit.service.JdbcComplaintService;
import com.municipality.vendorpermit.service.JdbcReportQueryService;
import com.municipality.vendorpermit.service.JdbcViolationService;
import com.municipality.vendorpermit.service.MicrozoneService;
import com.municipality.vendorpermit.service.PeerVouchService;
import com.municipality.vendorpermit.service.PermitService;
import com.svp.model.ApplicationSubmissionResult;
import com.svp.model.Choice;
import com.svp.model.Shift;
import com.svp.service.ApplicationService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Controller
@RequestMapping("/vendor")
public class VendorController {

    private final AuthService authService;
    private final PermitService permitService;
    private final MicrozoneService microzoneService;
    private final ComplaintService complaintService;
    private final InspectionService inspectionService;
    private final ObjectProvider<PeerVouchService> peerVouchServiceProvider;
    private final ObjectProvider<JdbcAllocationQueryService> queryServiceProvider;
    private final ObjectProvider<JdbcCertificateAdapterService> certAdapterProvider;
    private final ObjectProvider<JdbcReportQueryService> reportQueryProvider;
    private final ObjectProvider<JdbcComplaintService> complaintServiceProvider;
    private final ObjectProvider<JdbcViolationService> violationServiceProvider;

    public VendorController(AuthService authService,
                            PermitService permitService,
                            MicrozoneService microzoneService,
                            ComplaintService complaintService,
                            InspectionService inspectionService,
                            ObjectProvider<PeerVouchService> peerVouchServiceProvider,
                            ObjectProvider<JdbcAllocationQueryService> queryServiceProvider,
                            ObjectProvider<JdbcCertificateAdapterService> certAdapterProvider,
                            ObjectProvider<JdbcReportQueryService> reportQueryProvider,
                            ObjectProvider<JdbcComplaintService> complaintServiceProvider,
                            ObjectProvider<JdbcViolationService> violationServiceProvider) {
        this.authService = authService;
        this.permitService = permitService;
        this.microzoneService = microzoneService;
        this.complaintService = complaintService;
        this.inspectionService = inspectionService;
        this.peerVouchServiceProvider = peerVouchServiceProvider;
        this.queryServiceProvider = queryServiceProvider;
        this.certAdapterProvider = certAdapterProvider;
        this.reportQueryProvider = reportQueryProvider;
        this.complaintServiceProvider = complaintServiceProvider;
        this.violationServiceProvider = violationServiceProvider;
    }

    @GetMapping("/dashboard")
    public String dashboard(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (rqs != null) {
            try {
                var data = rqs.loadVendorDashboard(currentUser.getUserId());
                model.addAttribute("mysqlMode", true);
                model.addAttribute("vendor", data.vendor());
                model.addAttribute("vouchCount", data.vouchCount());
                model.addAttribute("activePermit", data.activePermit());
                model.addAttribute("applications", data.applications());
                model.addAttribute("violationCount", data.violationCount());
                model.addAttribute("complaintCount", data.complaintCount());
            } catch (SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("applications", List.of());
                model.addAttribute("violationCount", 0);
                model.addAttribute("complaintCount", 0);
                model.addAttribute("errorMessage", "Unable to load vendor dashboard.");
            }
            return "vendor/dashboard";
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        Permit activePermit = permitService.getActivePermitForVendor(vendor.getId()).orElse(null);

        model.addAttribute("vendor", vendor);
        model.addAttribute("vouchCount", authService.getVouchCount(vendor.getId()));
        model.addAttribute("activePermit", activePermit);
        model.addAttribute("applications", permitService.getApplicationsForVendor(vendor.getId()));
        model.addAttribute("violations", inspectionService.getViolationsForVendor(vendor.getId()));
        model.addAttribute("complaints", complaintService.getComplaintsForVendor(vendor.getId()));
        return "vendor/dashboard";
    }

    @PostMapping("/vouch")
    public String vouchForVendor(@AuthenticationPrincipal CustomUserDetails currentUser,
                                 @RequestParam("targetVendorCode") String targetVendorCode,
                                 RedirectAttributes redirectAttributes) {
        PeerVouchService jdbcVouch = peerVouchServiceProvider.getIfAvailable();
        if (jdbcVouch != null) {
            try {
                var outcome = jdbcVouch.vouchForVendor(
                        currentUser.getUserId(), targetVendorCode, currentUser.getUserId().intValue());
                redirectAttributes.addFlashAttribute("successMessage",
                        "Vouch recorded for " + targetVendorCode + ". Valid vouches: "
                                + outcome.validVouches() + " — Status: " + outcome.verification()
                                + " (" + outcome.reviewState() + ").");
            } catch (BusinessRuleException | ResourceNotFoundException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return "redirect:/vendor/dashboard";
        }

        Vendor voucher = authService.getVendorByUserId(currentUser.getUserId());
        try {
            Vendor target = authService.vouchForVendor(voucher, targetVendorCode);
            long count = authService.getVouchCount(target.getId());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Vouch recorded for " + target.getUser().getName() + " (" + target.getVendorCode()
                            + "). Total vouches: " + count + "/2 — Status: "
                            + target.getVerificationStatus().getDisplayName() + ".");
        } catch (BusinessRuleException | ResourceNotFoundException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/vendor/dashboard";
    }

    @GetMapping("/apply")
    public String showApplyForm(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (qs != null && ca != null) {
            try {
                populateMysqlApplyModel(currentUser.getUserId(), qs, ca, model);
                return "vendor/apply";
            } catch (SQLException ex) {
                model.addAttribute("errorMessage", "Unable to load allocation windows and slots.");
                model.addAttribute("mysqlMode", true);
                return "vendor/apply";
            }
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        if (!model.containsAttribute("applicationDto")) {
            model.addAttribute("applicationDto", new PermitApplicationDto());
        }
        model.addAttribute("vendor", vendor);
        model.addAttribute("activePermit", permitService.getActivePermitForVendor(vendor.getId()).orElse(null));
        model.addAttribute("zones", microzoneService.findAllActive());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "vendor/apply";
    }

    @PostMapping("/apply")
    public String submitApplication(@AuthenticationPrincipal CustomUserDetails currentUser,
                                    @RequestParam(value = "windowId", required = false) Integer windowId,
                                    @RequestParam(value = "preferredZoneId", required = false) Long preferredZoneId,
                                    @RequestParam(value = "slotId", required = false) List<Integer> slotIds,
                                    @RequestParam(value = "shift", required = false) List<String> shifts,
                                    @RequestParam(value = "stallDetails", required = false) String stallDetails,
                                    @Valid @ModelAttribute("applicationDto") PermitApplicationDto dto,
                                    BindingResult bindingResult,
                                    @RequestParam(value = "document", required = false) MultipartFile document,
                                    Model model,
                                    RedirectAttributes redirectAttributes) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (qs != null && ca != null) {
            int vendorId = currentUser.getUserId().intValue();
            try {
                if (windowId == null) {
                    throw new IllegalArgumentException("Please select an open allocation window.");
                }
                List<Choice> choices = parseChoices(slotIds, shifts);
                if (choices.isEmpty()) {
                    throw new IllegalArgumentException("Please select at least one slot and shift preference.");
                }
                if (new java.util.HashSet<>(choices).size() < choices.size()) {
                    throw new IllegalArgumentException("1st and 2nd preference cannot be the same slot and shift.");
                }

                byte[] docBytes = null;
                String docName = null;
                String docContentType = null;
                if (document != null && !document.isEmpty()) {
                    docBytes = document.getBytes();
                    docName = document.getOriginalFilename();
                    docContentType = document.getContentType();
                }

                Integer prefZoneInt = preferredZoneId != null ? preferredZoneId.intValue() : null;
                if (prefZoneInt != null) {
                    boolean zoneValid = qs.listZonesWithCategories().stream()
                            .anyMatch(z -> z.zoneId() == prefZoneInt && z.vendingAllowed());
                    if (!zoneValid) {
                        throw new IllegalArgumentException("Selected preferred zone is not open for vending.");
                    }
                }

                var morningMap = qs.listSlots(null, Shift.MORNING).stream()
                        .collect(java.util.stream.Collectors.toMap(com.svp.model.SlotView::slotId, s -> s, (a, b) -> a));
                var eveningMap = qs.listSlots(null, Shift.EVENING).stream()
                        .collect(java.util.stream.Collectors.toMap(com.svp.model.SlotView::slotId, s -> s, (a, b) -> a));
                for (Choice ch : choices) {
                    var slotView = (ch.shift() == Shift.EVENING ? eveningMap : morningMap).get(ch.slotId());
                    if (slotView == null || slotView.taken()) {
                        throw new IllegalArgumentException(
                                "Selected slot #" + ch.slotId() + " is occupied or unavailable for " + ch.shift() + " shift.");
                    }
                }

                ApplicationSubmissionResult res = ApplicationService.submit(
                        vendorId, windowId, prefZoneInt, choices,
                        stallDetails, docName, docContentType, docBytes);

                if (!res.submitted()) {
                    model.addAttribute("errorMessage", res.eligibility().reasonText());
                    populateMysqlApplyModel(currentUser.getUserId(), qs, ca, model);
                    return "vendor/apply";
                }

                redirectAttributes.addFlashAttribute("successMessage",
                        "Application #" + res.appId() + " submitted! Track its progress below.");
                return "redirect:/vendor/applications";
            } catch (IllegalArgumentException | IOException ex) {
                model.addAttribute("errorMessage", ex.getMessage());
                try {
                    populateMysqlApplyModel(currentUser.getUserId(), qs, ca, model);
                } catch (SQLException ignored) {
                    model.addAttribute("mysqlMode", true);
                }
                return "vendor/apply";
            } catch (SQLException ex) {
                model.addAttribute("errorMessage", "Unable to submit application right now. Please try again.");
                try {
                    populateMysqlApplyModel(currentUser.getUserId(), qs, ca, model);
                } catch (SQLException ignored) {
                    model.addAttribute("mysqlMode", true);
                }
                return "vendor/apply";
            }
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        if (bindingResult.hasErrors()) {
            model.addAttribute("vendor", vendor);
            model.addAttribute("activePermit", permitService.getActivePermitForVendor(vendor.getId()).orElse(null));
            model.addAttribute("zones", microzoneService.findAllActive());
            model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
            return "vendor/apply";
        }
        try {
            permitService.submitApplication(vendor, dto.getPreferredZoneId(), dto.getStallDetails(), document);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Permit application submitted successfully! You can track its status below.");
            return "redirect:/vendor/applications";
        } catch (BusinessRuleException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("vendor", vendor);
            model.addAttribute("activePermit", permitService.getActivePermitForVendor(vendor.getId()).orElse(null));
            model.addAttribute("zones", microzoneService.findAllActive());
            model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
            return "vendor/apply";
        }
    }

    @GetMapping("/applications")
    public String viewApplications(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (qs != null && ca != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("vendor", ca.loadVendorByUserId(currentUser.getUserId()));
                model.addAttribute("applications", qs.listVendorApplications(currentUser.getUserId().intValue()));
            } catch (SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("applications", List.of());
                model.addAttribute("errorMessage", "Unable to load your applications.");
            }
            return "vendor/applications";
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        model.addAttribute("vendor", vendor);
        model.addAttribute("applications", permitService.getApplicationsForVendor(vendor.getId()));
        return "vendor/applications";
    }

    @GetMapping("/permit")
    public String viewPermit(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (qs != null && ca != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("vendor", ca.loadVendorByUserId(currentUser.getUserId()));
                var permits = qs.listVendorPermits(currentUser.getUserId().intValue());
                var activePermit = permits.stream().filter(p -> "ACTIVE".equals(p.status())).findFirst().orElse(null);
                var reservedPermit = permits.stream().filter(p -> "RESERVED".equals(p.status())).findFirst().orElse(null);
                model.addAttribute("activePermit", activePermit);
                model.addAttribute("reservedPermit", reservedPermit);
                model.addAttribute("permitHistory", permits);
            } catch (SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("permitHistory", List.of());
                model.addAttribute("errorMessage", "Unable to load permit details.");
            }
            return "vendor/permit";
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        Permit activePermit = permitService.getActivePermitForVendor(vendor.getId()).orElse(null);

        model.addAttribute("vendor", vendor);
        model.addAttribute("activePermit", activePermit);
        model.addAttribute("permitHistory", permitService.getPermitsForVendor(vendor.getId()));
        return "vendor/permit";
    }

    @PostMapping("/permit/{id}/renew")
    public String renewPermit(@PathVariable Long id,
                              @AuthenticationPrincipal CustomUserDetails currentUser,
                              RedirectAttributes redirectAttributes) {
        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        try {
            Permit renewed = permitService.renewPermit(id, vendor);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Permit " + renewed.getPermitNumber() + " renewed until " + renewed.getExpiryDate()
                            + "! Your PDF Stall Certificate now reflects the updated validity.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/vendor/permit";
    }

    @PostMapping("/permit/{id}/surrender")
    public String surrenderPermit(@PathVariable Long id,
                                  @AuthenticationPrincipal CustomUserDetails currentUser,
                                  RedirectAttributes redirectAttributes) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        if (qs != null) {
            try {
                int vendorId = currentUser.getUserId().intValue();
                var ownedPermit = qs.listVendorPermits(vendorId).stream()
                        .filter(p -> p.permitId() == id)
                        .findFirst()
                        .orElseThrow(() -> new AccessDeniedException("You do not own permit #" + id));
                if (!"ACTIVE".equals(ownedPermit.status())) {
                    redirectAttributes.addFlashAttribute("errorMessage",
                            "Only ACTIVE permits can be surrendered. Current status: " + ownedPermit.status() + ".");
                    return "redirect:/vendor/permit";
                }
                com.svp.service.PermitService.releasePermit(id, "CANCELLED", vendorId);
                redirectAttributes.addFlashAttribute("successMessage", "Permit cancelled and slot released.");
            } catch (IllegalArgumentException | IllegalStateException | SQLException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return "redirect:/vendor/permit";
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        try {
            int promoted = permitService.surrenderPermit(id, vendor);
            String msg = "Your permit has been surrendered and the microzone spot is now freed.";
            if (promoted > 0) {
                msg += " (" + promoted + " waitlisted vendor automatically promoted.)";
            }
            redirectAttributes.addFlashAttribute("successMessage", msg);
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/vendor/permit";
    }

    @GetMapping("/complaints")
    public String viewComplaints(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        JdbcComplaintService jcs = complaintServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (jcs != null && ca != null) {
            if (!model.containsAttribute("complaintDto")) {
                model.addAttribute("complaintDto", new ComplaintFormDto());
            }
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("vendor", ca.loadVendorByUserId(currentUser.getUserId()));
                model.addAttribute("complaints", jcs.getComplaintsForVendor(currentUser.getUserId()));
            } catch (SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("complaints", List.of());
                model.addAttribute("errorMessage", "Unable to load complaints.");
            }
            model.addAttribute("complaintTypes", ComplaintType.values());
            return "vendor/complaints";
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        if (!model.containsAttribute("complaintDto")) {
            model.addAttribute("complaintDto", new ComplaintFormDto());
        }
        model.addAttribute("vendor", vendor);
        model.addAttribute("complaints", complaintService.getComplaintsForVendor(vendor.getId()));
        model.addAttribute("complaintTypes", ComplaintType.values());
        return "vendor/complaints";
    }

    @PostMapping("/complaints")
    public String submitComplaint(@AuthenticationPrincipal CustomUserDetails currentUser,
                                  @Valid @ModelAttribute("complaintDto") ComplaintFormDto dto,
                                  BindingResult bindingResult,
                                  Model model,
                                  RedirectAttributes redirectAttributes) {
        JdbcComplaintService jcs = complaintServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (jcs != null && ca != null) {
            if (bindingResult.hasErrors()) {
                try {
                    model.addAttribute("mysqlMode", true);
                    model.addAttribute("vendor", ca.loadVendorByUserId(currentUser.getUserId()));
                    model.addAttribute("complaints", jcs.getComplaintsForVendor(currentUser.getUserId()));
                } catch (SQLException ignored) {
                    model.addAttribute("mysqlMode", true);
                    model.addAttribute("complaints", List.of());
                }
                model.addAttribute("complaintTypes", ComplaintType.values());
                return "vendor/complaints";
            }
            try {
                jcs.submitComplaint(currentUser.getUserId(), dto);
                redirectAttributes.addFlashAttribute("successMessage",
                        "Your " + dto.getType().getDisplayName().toLowerCase() + " has been filed.");
                return "redirect:/vendor/complaints";
            } catch (BusinessRuleException | ResourceNotFoundException | SQLException ex) {
                model.addAttribute("errorMessage", ex.getMessage());
                try {
                    model.addAttribute("mysqlMode", true);
                    model.addAttribute("vendor", ca.loadVendorByUserId(currentUser.getUserId()));
                    model.addAttribute("complaints", jcs.getComplaintsForVendor(currentUser.getUserId()));
                } catch (SQLException ignored) {
                    model.addAttribute("mysqlMode", true);
                    model.addAttribute("complaints", List.of());
                }
                model.addAttribute("complaintTypes", ComplaintType.values());
                return "vendor/complaints";
            }
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        if (bindingResult.hasErrors()) {
            model.addAttribute("vendor", vendor);
            model.addAttribute("complaints", complaintService.getComplaintsForVendor(vendor.getId()));
            model.addAttribute("complaintTypes", ComplaintType.values());
            return "vendor/complaints";
        }
        complaintService.submitComplaint(vendor, dto);
        redirectAttributes.addFlashAttribute("successMessage",
                "Your " + dto.getType().getDisplayName().toLowerCase() + " has been filed.");
        return "redirect:/vendor/complaints";
    }

    @GetMapping("/violations")
    public String viewViolations(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
        JdbcViolationService jvs = violationServiceProvider.getIfAvailable();
        JdbcCertificateAdapterService ca = certAdapterProvider.getIfAvailable();
        if (jvs != null && ca != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("vendor", ca.loadVendorByUserId(currentUser.getUserId()));
                model.addAttribute("violations", jvs.getViolationsForVendor(currentUser.getUserId()));
            } catch (SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("violations", List.of());
                model.addAttribute("errorMessage", "Unable to load violations.");
            }
            return "vendor/violations";
        }

        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        model.addAttribute("vendor", vendor);
        model.addAttribute("violations", inspectionService.getViolationsForVendor(vendor.getId()));
        return "vendor/violations";
    }

    private void populateMysqlApplyModel(long userId,
                                         JdbcAllocationQueryService qs,
                                         JdbcCertificateAdapterService ca,
                                         Model model) throws SQLException {
        model.addAttribute("mysqlMode", true);
        model.addAttribute("vendor", ca.loadVendorByUserId(userId));
        var openWindows = qs.listWindows().stream().filter(w -> "OPEN".equals(w.status())).toList();
        model.addAttribute("windows", openWindows);
        model.addAttribute("zones", qs.listZonesWithCategories().stream()
                .filter(JdbcAllocationQueryService.ZoneSummary::vendingAllowed).toList());
        model.addAttribute("morningSlots", qs.listSlots(null, Shift.MORNING));
        model.addAttribute("eveningSlots", qs.listSlots(null, Shift.EVENING));
        var active = qs.listVendorPermits((int) userId).stream()
                .filter(p -> "ACTIVE".equals(p.status())).findFirst().orElse(null);
        model.addAttribute("activePermit", active);
    }

    private static List<Choice> parseChoices(List<Integer> slotIds, List<String> shifts) {
        List<Choice> choices = new ArrayList<>();
        if (slotIds == null || shifts == null) {
            return choices;
        }
        int count = Math.min(slotIds.size(), shifts.size());
        for (int i = 0; i < count; i++) {
            Integer sid = slotIds.get(i);
            String sh = shifts.get(i);
            if (sid != null && sid > 0 && sh != null && !sh.isBlank()) {
                choices.add(new Choice(sid, Shift.valueOf(sh.trim().toUpperCase())));
            }
        }
        return choices;
    }
}
