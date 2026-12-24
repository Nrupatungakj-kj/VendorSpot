package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.VendorVerificationService;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@Profile({"mysql-test", "mysql"})
public class VerificationReviewController {

    private final VendorVerificationService verificationService;

    public VerificationReviewController(VendorVerificationService verificationService) {
        this.verificationService = verificationService;
    }

    @GetMapping("/inspector/verification")
    @PreAuthorize("hasAnyRole('ADMIN', 'INSPECTOR')")
    public String listVerificationQueue(Model model) {
        model.addAttribute("vendors", verificationService.listPendingAndFlaggedVendors());
        return "inspector/verification";
    }

    @PostMapping({"/inspector/verification/{id}/verify", "/admin/vendors/{id}/verify"})
    @PreAuthorize("hasAnyRole('ADMIN', 'INSPECTOR')")
    public String approveVendor(@PathVariable long id,
                                @RequestParam(value = "reason", required = false) String reason,
                                @AuthenticationPrincipal CustomUserDetails currentUser,
                                RedirectAttributes redirectAttributes) {
        try {
            verificationService.staffApprove(id, currentUser.getUserId(), reason);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Vendor #" + id + " verified and approved for P1 eligibility.");
        } catch (BusinessRuleException | ResourceNotFoundException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/inspector/verification";
    }

    @PostMapping({"/inspector/verification/{id}/reject", "/admin/vendors/{id}/reject"})
    @PreAuthorize("hasAnyRole('ADMIN', 'INSPECTOR')")
    public String rejectVendor(@PathVariable long id,
                               @RequestParam(value = "reason", required = false) String reason,
                               @AuthenticationPrincipal CustomUserDetails currentUser,
                               RedirectAttributes redirectAttributes) {
        try {
            verificationService.staffReject(id, currentUser.getUserId(), reason);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Vendor #" + id + " verification rejected.");
        } catch (BusinessRuleException | ResourceNotFoundException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/inspector/verification";
    }
}
