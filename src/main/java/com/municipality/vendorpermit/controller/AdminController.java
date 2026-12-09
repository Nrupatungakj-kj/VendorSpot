package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.dto.MicrozoneFormDto;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.PermitApplication;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.ApplicationStatus;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import com.municipality.vendorpermit.entity.enums.FineStatus;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.repository.PermitRepository;
import com.municipality.vendorpermit.repository.VendorRepository;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.ComplaintService;
import com.municipality.vendorpermit.service.InspectionService;
import com.municipality.vendorpermit.service.MicrozoneService;
import com.municipality.vendorpermit.service.PermitService;
import com.municipality.vendorpermit.service.ReportService;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/admin")
public class AdminController {

    private final ReportService reportService;
    private final MicrozoneService microzoneService;
    private final PermitService permitService;
    private final VendorRepository vendorRepository;
    private final PermitRepository permitRepository;
    private final AuthService authService;
    private final InspectionService inspectionService;
    private final ComplaintService complaintService;

    public AdminController(ReportService reportService,
                           MicrozoneService microzoneService,
                           PermitService permitService,
                           VendorRepository vendorRepository,
                           PermitRepository permitRepository,
                           AuthService authService,
                           InspectionService inspectionService,
                           ComplaintService complaintService) {
        this.reportService = reportService;
        this.microzoneService = microzoneService;
        this.permitService = permitService;
        this.vendorRepository = vendorRepository;
        this.permitRepository = permitRepository;
        this.authService = authService;
        this.inspectionService = inspectionService;
        this.complaintService = complaintService;
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        model.addAttribute("stats", reportService.getAdminDashboardStats());
        model.addAttribute("zoneRows", reportService.getZoneReportRows());
        List<PermitApplication> pendingApps = permitService.getAllApplications().stream()
                .filter(a -> a.getStatus() == ApplicationStatus.PENDING || a.getStatus() == ApplicationStatus.WAITLISTED)
                .toList();
        model.addAttribute("pendingApplications", pendingApps);
        return "admin/dashboard";
    }

    @GetMapping("/zones")
    public String listZones(Model model) {
        if (!model.containsAttribute("zoneForm")) {
            model.addAttribute("zoneForm", new MicrozoneFormDto());
        }
        model.addAttribute("zones", microzoneService.findAll());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        model.addAttribute("categories", VendorCategory.values());
        model.addAttribute("statuses", ZoneStatus.values());
        return "admin/zones";
    }

    @PostMapping("/zones")
    public String createZone(@Valid @ModelAttribute("zoneForm") MicrozoneFormDto dto,
                             BindingResult bindingResult,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("zones", microzoneService.findAll());
            model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
            model.addAttribute("categories", VendorCategory.values());
            model.addAttribute("statuses", ZoneStatus.values());
            return "admin/zones";
        }
        try {
            Microzone created = microzoneService.createZone(dto);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Microzone '" + created.getName() + "' (" + created.getCode() + ") created.");
            return "redirect:/admin/zones";
        } catch (BusinessRuleException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("zones", microzoneService.findAll());
            model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
            model.addAttribute("categories", VendorCategory.values());
            model.addAttribute("statuses", ZoneStatus.values());
            return "admin/zones";
        }
    }

    @GetMapping("/zones/{id}/edit")
    public String editZoneForm(@PathVariable Long id, Model model) {
        Microzone zone = microzoneService.findById(id);
        MicrozoneFormDto dto = new MicrozoneFormDto();
        dto.setId(zone.getId());
        dto.setCode(zone.getCode());
        dto.setName(zone.getName());
        dto.setArea(zone.getArea());
        dto.setAddress(zone.getAddress());
        dto.setLandmark(zone.getLandmark());
        dto.setLatitude(zone.getLatitude());
        dto.setLongitude(zone.getLongitude());
        dto.setCapacity(zone.getCapacity());
        dto.setAllowedCategories(zone.getAllowedCategories());
        dto.setStatus(zone.getStatus());
        dto.setDescription(zone.getDescription());

        model.addAttribute("zoneForm", dto);
        model.addAttribute("categories", VendorCategory.values());
        model.addAttribute("statuses", ZoneStatus.values());
        return "admin/zone-edit";
    }

    @PostMapping("/zones/{id}/edit")
    public String updateZone(@PathVariable Long id,
                             @Valid @ModelAttribute("zoneForm") MicrozoneFormDto dto,
                             BindingResult bindingResult,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            dto.setId(id);
            model.addAttribute("categories", VendorCategory.values());
            model.addAttribute("statuses", ZoneStatus.values());
            return "admin/zone-edit";
        }
        try {
            int promoted = microzoneService.updateZone(id, dto);
            String msg = "Microzone updated successfully.";
            if (promoted > 0) {
                msg += " Auto-promoted " + promoted + " waitlisted applicant(s) to the new capacity.";
            }
            redirectAttributes.addFlashAttribute("successMessage", msg);
            return "redirect:/admin/zones";
        } catch (BusinessRuleException ex) {
            dto.setId(id);
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("categories", VendorCategory.values());
            model.addAttribute("statuses", ZoneStatus.values());
            return "admin/zone-edit";
        }
    }

    @PostMapping("/zones/{id}/delete")
    public String deleteZone(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            microzoneService.deleteZone(id);
            redirectAttributes.addFlashAttribute("successMessage", "Microzone deleted.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/zones";
    }

    @GetMapping("/applications")
    public String listApplications(@RequestParam(value = "status", required = false) String statusFilter, Model model) {
        List<PermitApplication> applications = permitService.getAllApplications();
        if (statusFilter != null && !statusFilter.isBlank() && !"ALL".equalsIgnoreCase(statusFilter)) {
            try {
                ApplicationStatus filter = ApplicationStatus.valueOf(statusFilter.toUpperCase());
                applications = applications.stream()
                        .filter(a -> a.getStatus() == filter)
                        .toList();
            } catch (IllegalArgumentException ignored) {
                statusFilter = "ALL";
            }
        } else {
            statusFilter = "ALL";
        }

        model.addAttribute("applications", applications);
        model.addAttribute("selectedStatus", statusFilter);
        model.addAttribute("statuses", ApplicationStatus.values());
        model.addAttribute("occupancyMap", microzoneService.getOccupancyMap());
        return "admin/applications";
    }

    @PostMapping("/applications/{id}/approve")
    public String approveApplication(@PathVariable Long id,
                                     @RequestParam(value = "remarks", required = false) String remarks,
                                     @AuthenticationPrincipal CustomUserDetails adminUser,
                                     RedirectAttributes redirectAttributes) {
        try {
            String message = permitService.approveApplication(id, adminUser.getUser(), remarks);
            redirectAttributes.addFlashAttribute("successMessage", message);
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/applications";
    }

    @PostMapping("/applications/{id}/waitlist")
    public String waitlistApplication(@PathVariable Long id,
                                      @RequestParam(value = "remarks", required = false) String remarks,
                                      @AuthenticationPrincipal CustomUserDetails adminUser,
                                      RedirectAttributes redirectAttributes) {
        try {
            permitService.waitlistApplication(id, adminUser.getUser(), remarks);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Application #" + id + " placed on microzone waiting list.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/applications";
    }

    @PostMapping("/applications/{id}/reject")
    public String rejectApplication(@PathVariable Long id,
                                    @RequestParam(value = "remarks", required = false) String remarks,
                                    @AuthenticationPrincipal CustomUserDetails adminUser,
                                    RedirectAttributes redirectAttributes) {
        try {
            permitService.rejectApplication(id, adminUser.getUser(), remarks);
            redirectAttributes.addFlashAttribute("successMessage", "Application #" + id + " rejected.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/applications";
    }

    @GetMapping("/permits")
    public String listPermits(Model model) {
        model.addAttribute("permits", permitService.getAllPermits());
        return "admin/permits";
    }

    @PostMapping("/permits/{id}/revoke")
    public String revokePermit(@PathVariable Long id,
                               @RequestParam(value = "reason", required = false) String reason,
                               RedirectAttributes redirectAttributes) {
        try {
            int promoted = permitService.revokePermit(id, reason);
            String msg = "Permit revoked and spot freed.";
            if (promoted > 0) {
                msg += " Automatically promoted " + promoted + " waitlisted applicant(s)!";
            }
            redirectAttributes.addFlashAttribute("successMessage", msg);
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/permits";
    }

    @GetMapping("/vendors")
    public String listVendors(@RequestParam(value = "q", required = false) String query, Model model) {
        List<Vendor> vendors = vendorRepository.findAllByOrderByRegisteredAtDesc();
        if (query != null && !query.isBlank()) {
            String q = query.trim().toLowerCase();
            vendors = vendors.stream()
                    .filter(v -> v.getUser().getName().toLowerCase().contains(q)
                            || v.getVendorCode().toLowerCase().contains(q)
                            || v.getUser().getPhone().toLowerCase().contains(q)
                            || (v.getUser().getEmail() != null && v.getUser().getEmail().toLowerCase().contains(q))
                            || (v.getIdNumber() != null && v.getIdNumber().toLowerCase().contains(q))
                            || (v.getBusinessName() != null && v.getBusinessName().toLowerCase().contains(q)))
                    .toList();
        }
        Map<Long, Boolean> activePermitMap = new HashMap<>();
        for (Vendor v : vendors) {
            activePermitMap.put(v.getId(), permitRepository.existsByVendorIdAndStatus(v.getId(), PermitStatus.ACTIVE));
        }

        model.addAttribute("vendors", vendors);
        model.addAttribute("activePermitMap", activePermitMap);
        model.addAttribute("query", query != null ? query : "");
        return "admin/vendors";
    }

    @PostMapping("/vendors/{userId}/toggle-status")
    public String toggleVendorStatus(@PathVariable Long userId,
                                     @AuthenticationPrincipal CustomUserDetails adminUser,
                                     RedirectAttributes redirectAttributes) {
        try {
            authService.toggleUserStatus(userId, adminUser.getUserId());
            redirectAttributes.addFlashAttribute("successMessage", "Vendor account status updated.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/vendors";
    }

    @GetMapping("/users")
    public String listUsers(@RequestParam(value = "q", required = false) String query, Model model) {
        List<User> users = authService.searchUsers(query);
        model.addAttribute("users", users);
        model.addAttribute("roles", Role.values());
        model.addAttribute("query", query != null ? query : "");
        return "admin/users";
    }

    @PostMapping("/users/{id}/role")
    public String changeUserRole(@PathVariable Long id,
                                 @RequestParam("role") Role role,
                                 @AuthenticationPrincipal CustomUserDetails adminUser,
                                 RedirectAttributes redirectAttributes) {
        try {
            User updated = authService.changeUserRole(id, role, adminUser.getUserId());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Updated role for " + updated.getName() + " to " + updated.getRole().getDisplayName() + ".");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/users/{id}/toggle-status")
    public String toggleUserStatus(@PathVariable Long id,
                                   @AuthenticationPrincipal CustomUserDetails adminUser,
                                   RedirectAttributes redirectAttributes) {
        try {
            authService.toggleUserStatus(id, adminUser.getUserId());
            redirectAttributes.addFlashAttribute("successMessage", "User account status updated.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    @GetMapping("/violations")
    public String listViolations(Model model) {
        model.addAttribute("violations", inspectionService.getAllViolations());
        model.addAttribute("fineStatuses", FineStatus.values());
        return "admin/violations";
    }

    @PostMapping("/violations/{id}/fine-status")
    public String updateFineStatus(@PathVariable Long id,
                                   @RequestParam("fineStatus") FineStatus fineStatus,
                                   RedirectAttributes redirectAttributes) {
        inspectionService.updateFineStatus(id, fineStatus);
        redirectAttributes.addFlashAttribute("successMessage",
                "Violation #" + id + " fine status updated to " + fineStatus.getDisplayName() + ".");
        return "redirect:/admin/violations";
    }

    @GetMapping("/complaints")
    public String listComplaints(Model model) {
        model.addAttribute("complaints", complaintService.getAllComplaints());
        model.addAttribute("complaintStatuses", ComplaintStatus.values());
        return "admin/complaints";
    }

    @PostMapping("/complaints/{id}/update")
    public String updateComplaint(@PathVariable Long id,
                                  @RequestParam("status") ComplaintStatus status,
                                  @RequestParam(value = "adminResponse", required = false) String adminResponse,
                                  @AuthenticationPrincipal CustomUserDetails adminUser,
                                  RedirectAttributes redirectAttributes) {
        complaintService.updateComplaint(id, status, adminResponse, adminUser.getUser());
        redirectAttributes.addFlashAttribute("successMessage", "Complaint/Appeal #" + id + " updated.");
        return "redirect:/admin/complaints";
    }

    @GetMapping("/reports")
    public String reports(Model model) {
        model.addAttribute("stats", reportService.getAdminDashboardStats());
        model.addAttribute("zoneRows", reportService.getZoneReportRows());
        model.addAttribute("categoryRows", reportService.getCategoryReportRows());
        return "admin/reports";
    }
}
