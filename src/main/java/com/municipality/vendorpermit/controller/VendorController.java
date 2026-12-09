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
import com.municipality.vendorpermit.service.MicrozoneService;
import com.municipality.vendorpermit.service.PermitService;
import jakarta.validation.Valid;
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

@Controller
@RequestMapping("/vendor")
public class VendorController {

    private final AuthService authService;
    private final PermitService permitService;
    private final MicrozoneService microzoneService;
    private final ComplaintService complaintService;
    private final InspectionService inspectionService;

    public VendorController(AuthService authService,
                            PermitService permitService,
                            MicrozoneService microzoneService,
                            ComplaintService complaintService,
                            InspectionService inspectionService) {
        this.authService = authService;
        this.permitService = permitService;
        this.microzoneService = microzoneService;
        this.complaintService = complaintService;
        this.inspectionService = inspectionService;
    }

    @GetMapping("/dashboard")
    public String dashboard(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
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
                                    @Valid @ModelAttribute("applicationDto") PermitApplicationDto dto,
                                    BindingResult bindingResult,
                                    @RequestParam(value = "document", required = false) MultipartFile document,
                                    Model model,
                                    RedirectAttributes redirectAttributes) {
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
        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        model.addAttribute("vendor", vendor);
        model.addAttribute("applications", permitService.getApplicationsForVendor(vendor.getId()));
        return "vendor/applications";
    }

    @GetMapping("/permit")
    public String viewPermit(@AuthenticationPrincipal CustomUserDetails currentUser, Model model) {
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
        Vendor vendor = authService.getVendorByUserId(currentUser.getUserId());
        model.addAttribute("vendor", vendor);
        model.addAttribute("violations", inspectionService.getViolationsForVendor(vendor.getId()));
        return "vendor/violations";
    }
}
