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
import com.municipality.vendorpermit.service.AdminAllocationService;
import com.municipality.vendorpermit.service.AuthService;
import com.municipality.vendorpermit.service.ComplaintService;
import com.municipality.vendorpermit.service.InspectionService;
import com.municipality.vendorpermit.service.JdbcAllocationQueryService;
import com.municipality.vendorpermit.service.JdbcComplaintService;
import com.municipality.vendorpermit.service.JdbcReportQueryService;
import com.municipality.vendorpermit.service.JdbcViolationService;
import com.municipality.vendorpermit.service.MicrozoneService;
import com.municipality.vendorpermit.service.PermitService;
import com.municipality.vendorpermit.service.ReportService;
import com.svp.model.DrawResult;
import com.svp.model.Shift;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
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

import java.time.LocalDate;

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
    private final ObjectProvider<JdbcAllocationQueryService> queryServiceProvider;
    private final ObjectProvider<AdminAllocationService> adminAllocationServiceProvider;
    private final ObjectProvider<JdbcReportQueryService> reportQueryProvider;
    private final ObjectProvider<JdbcComplaintService> complaintServiceProvider;
    private final ObjectProvider<JdbcViolationService> violationServiceProvider;

    public AdminController(ReportService reportService,
                           MicrozoneService microzoneService,
                           PermitService permitService,
                           VendorRepository vendorRepository,
                           PermitRepository permitRepository,
                           AuthService authService,
                           InspectionService inspectionService,
                           ComplaintService complaintService,
                           ObjectProvider<JdbcAllocationQueryService> queryServiceProvider,
                           ObjectProvider<AdminAllocationService> adminAllocationServiceProvider,
                           ObjectProvider<JdbcReportQueryService> reportQueryProvider,
                           ObjectProvider<JdbcComplaintService> complaintServiceProvider,
                           ObjectProvider<JdbcViolationService> violationServiceProvider) {
        this.reportService = reportService;
        this.microzoneService = microzoneService;
        this.permitService = permitService;
        this.vendorRepository = vendorRepository;
        this.permitRepository = permitRepository;
        this.authService = authService;
        this.inspectionService = inspectionService;
        this.complaintService = complaintService;
        this.queryServiceProvider = queryServiceProvider;
        this.adminAllocationServiceProvider = adminAllocationServiceProvider;
        this.reportQueryProvider = reportQueryProvider;
        this.complaintServiceProvider = complaintServiceProvider;
        this.violationServiceProvider = violationServiceProvider;
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        if (rqs != null && qs != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("stats", rqs.getAdminDashboardStats());
                model.addAttribute("zoneRows", rqs.getZoneReportRows());
                model.addAttribute("pendingApplications", qs.listAdminApplications(null, null, 0, 10).items());
            } catch (java.sql.SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("stats", Map.of("totalVendors", 0L, "pendingApps", 0L, "waitlistedApps", 0L,
                        "occupancyPercent", 0, "activePermits", 0L, "totalCapacity", 0L,
                        "totalViolations", 0L, "unpaidFines", 0L, "openComplaints", 0L));
                model.addAttribute("zoneRows", List.of());
                model.addAttribute("pendingApplications", List.of());
                model.addAttribute("errorMessage", "Unable to load admin dashboard.");
            }
            return "admin/dashboard";
        }

        model.addAttribute("stats", reportService.getAdminDashboardStats());
        model.addAttribute("zoneRows", reportService.getZoneReportRows());
        List<PermitApplication> pendingApps = permitService.getAllApplications().stream()
                .filter(a -> a.getStatus() == ApplicationStatus.PENDING || a.getStatus() == ApplicationStatus.WAITLISTED)
                .toList();
        model.addAttribute("pendingApplications", pendingApps);
        return "admin/dashboard";
    }

    private boolean isMysqlMode() {
        return reportQueryProvider.getIfAvailable() != null;
    }

    @GetMapping("/zones")
    public String listZones(Model model, RedirectAttributes redirectAttributes) {
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Zone management is read-only in MySQL mode. Use the Zones and Zones Map pages to view Bengaluru microzones.");
            return "redirect:/admin/dashboard";
        }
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
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Zone management is read-only in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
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
    public String editZoneForm(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Zone management is read-only in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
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
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Zone management is read-only in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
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
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Zone management is read-only in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
        try {
            microzoneService.deleteZone(id);
            redirectAttributes.addFlashAttribute("successMessage", "Microzone deleted.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/zones";
    }

    @GetMapping("/applications")
    public String listApplications(@RequestParam(value = "windowId", required = false) Integer windowId,
                                   @RequestParam(value = "status", required = false) String statusFilter,
                                   @RequestParam(value = "page", defaultValue = "0") int page,
                                   Model model) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        if (qs != null) {
            try {
                model.addAttribute("mysqlMode", true);
                var windows = qs.listWindows();
                model.addAttribute("windows", windows);
                Integer activeWindowId = windowId != null ? windowId
                        : (windows.isEmpty() ? null : windows.get(0).windowId());
                model.addAttribute("selectedWindowId", activeWindowId);
                model.addAttribute("selectedStatus", statusFilter != null && !statusFilter.isBlank() ? statusFilter.toUpperCase() : "ALL");
                model.addAttribute("groupedQueue", qs.getAdminQueueGroupedByStatus(activeWindowId));
                model.addAttribute("pagedApps", qs.listAdminApplications(activeWindowId, statusFilter, page, 20));
                model.addAttribute("waitlist", qs.listWaitlist(activeWindowId, 0, 50).items());
                model.addAttribute("drawHistory", qs.listDrawHistory(activeWindowId));
                model.addAttribute("auditHistory", qs.listAuditHistory(null, 0, 25).items());
                model.addAttribute("morningSlots", qs.listSlots(null, Shift.MORNING));
                model.addAttribute("eveningSlots", qs.listSlots(null, Shift.EVENING));
                model.addAttribute("p1Statuses", List.of("ALL", "SUBMITTED", "SELECTED", "WAITLISTED", "INELIGIBLE", "APPROVED", "REJECTED"));
            } catch (java.sql.SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("errorMessage", "Unable to load P1 allocation queue.");
            }
            return "admin/applications";
        }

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

    @PostMapping("/windows")
    @PreAuthorize("hasRole('ADMIN')")
    public String createOpenWindow(@RequestParam("name") String name,
                                   @RequestParam("permitStart") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate permitStart,
                                   @RequestParam("permitEnd") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate permitEnd,
                                   @AuthenticationPrincipal CustomUserDetails adminUser,
                                   RedirectAttributes redirectAttributes) {
        AdminAllocationService alloc = adminAllocationServiceProvider.getIfAvailable();
        if (alloc == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "P1 allocation service is only active in MySQL integration mode.");
            return "redirect:/admin/applications";
        }
        try {
            int windowId = alloc.createOpenWindow(name, permitStart, permitEnd, adminUser.getUserId().intValue());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Opened new allocation window #" + windowId + " (" + name.trim() + ").");
            return "redirect:/admin/applications?windowId=" + windowId;
        } catch (BusinessRuleException | java.sql.SQLException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/admin/applications";
        }
    }

    @PostMapping("/draw")
    @PreAuthorize("hasRole('ADMIN')")
    public String runAllocationDraw(@RequestParam("windowId") int windowId,
                                    @RequestParam(value = "seed", required = false) Long seed,
                                    @AuthenticationPrincipal CustomUserDetails adminUser,
                                    RedirectAttributes redirectAttributes) {
        AdminAllocationService alloc = adminAllocationServiceProvider.getIfAvailable();
        if (alloc == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "P1 draw service is only active in MySQL integration mode.");
            return "redirect:/admin/applications";
        }
        try {
            DrawResult res = alloc.runDraw(windowId, adminUser.getUserId().intValue(), seed);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Draw completed for window #" + windowId + " (seed " + res.seed() + "): "
                            + res.selected() + " SELECTED (RESERVED), "
                            + res.waitlisted() + " WAITLISTED, "
                            + res.ineligible() + " INELIGIBLE.");
        } catch (BusinessRuleException | java.sql.SQLException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/applications?windowId=" + windowId;
    }

    @PostMapping("/applications/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public String approveApplication(@PathVariable Long id,
                                     @RequestParam(value = "remarks", required = false) String remarks,
                                     @RequestParam(value = "windowId", required = false) Integer windowId,
                                     @AuthenticationPrincipal CustomUserDetails adminUser,
                                     RedirectAttributes redirectAttributes) {
        AdminAllocationService alloc = adminAllocationServiceProvider.getIfAvailable();
        if (alloc != null) {
            try {
                var res = alloc.approveSelectedApplication(id, adminUser.getUserId().intValue(), remarks);
                redirectAttributes.addFlashAttribute("successMessage",
                        "Application #" + id + " approved! Activated permit " + res.permitNumber() + ".");
            } catch (BusinessRuleException | com.municipality.vendorpermit.exception.ResourceNotFoundException | java.sql.SQLException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return windowId != null ? "redirect:/admin/applications?windowId=" + windowId : "redirect:/admin/applications";
        }

        try {
            String message = permitService.approveApplication(id, adminUser.getUser(), remarks);
            redirectAttributes.addFlashAttribute("successMessage", message);
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/applications";
    }

    @PostMapping("/applications/{id}/waitlist")
    @PreAuthorize("hasRole('ADMIN')")
    public String waitlistApplication(@PathVariable Long id,
                                      @RequestParam(value = "remarks", required = false) String remarks,
                                      @AuthenticationPrincipal CustomUserDetails adminUser,
                                      RedirectAttributes redirectAttributes) {
        if (queryServiceProvider.getIfAvailable() != null) {
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Manual waitlisting is retired in P1 MySQL mode; P1 draws manage waitlisting automatically.");
            return "redirect:/admin/applications";
        }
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
    @PreAuthorize("hasRole('ADMIN')")
    public String rejectApplication(@PathVariable Long id,
                                    @RequestParam(value = "remarks", required = false) String remarks,
                                    @RequestParam(value = "reason", required = false) String reason,
                                    @RequestParam(value = "windowId", required = false) Integer windowId,
                                    @AuthenticationPrincipal CustomUserDetails adminUser,
                                    RedirectAttributes redirectAttributes) {
        AdminAllocationService alloc = adminAllocationServiceProvider.getIfAvailable();
        if (alloc != null) {
            String finalReason = (reason != null && !reason.isBlank()) ? reason : remarks;
            try {
                var res = alloc.rejectSelectedApplication(id, adminUser.getUserId().intValue(), finalReason);
                String msg = "Application #" + id + " rejected and reserved permit cancelled.";
                if (res.promotedApplicationId().isPresent()) {
                    msg += " Waitlisted application #" + res.promotedApplicationId().get() + " promoted to SELECTED (RESERVED) for review.";
                }
                redirectAttributes.addFlashAttribute("successMessage", msg);
            } catch (BusinessRuleException | com.municipality.vendorpermit.exception.ResourceNotFoundException | java.sql.SQLException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return windowId != null ? "redirect:/admin/applications?windowId=" + windowId : "redirect:/admin/applications";
        }

        try {
            permitService.rejectApplication(id, adminUser.getUser(), remarks);
            redirectAttributes.addFlashAttribute("successMessage", "Application #" + id + " rejected.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/applications";
    }

    @PostMapping("/applications/{id}/override")
    @PreAuthorize("hasRole('ADMIN')")
    public String overrideApplication(@PathVariable Long id,
                                      @RequestParam("newSlotId") int newSlotId,
                                      @RequestParam("newShift") Shift newShift,
                                      @RequestParam("reason") String reason,
                                      @RequestParam(value = "windowId", required = false) Integer windowId,
                                      @AuthenticationPrincipal CustomUserDetails adminUser,
                                      RedirectAttributes redirectAttributes) {
        AdminAllocationService alloc = adminAllocationServiceProvider.getIfAvailable();
        if (alloc == null) {
            redirectAttributes.addFlashAttribute("errorMessage", "Override is only available in MySQL integration mode.");
            return "redirect:/admin/applications";
        }
        try {
            var res = alloc.overrideAllocation(id, newSlotId, newShift, adminUser.getUserId().intValue(), reason);
            redirectAttributes.addFlashAttribute("successMessage",
                    "Application #" + id + " overridden to slot #" + res.newSlotId() + " (" + res.newShift() + "). Status remains SELECTED for review.");
        } catch (BusinessRuleException | com.municipality.vendorpermit.exception.ResourceNotFoundException | java.sql.SQLException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return windowId != null ? "redirect:/admin/applications?windowId=" + windowId : "redirect:/admin/applications";
    }

    @GetMapping("/permits")
    public String listPermits(@RequestParam(value = "status", required = false) String statusFilter,
                              @RequestParam(value = "page", defaultValue = "0") int page,
                              Model model) {
        JdbcAllocationQueryService qs = queryServiceProvider.getIfAvailable();
        if (qs != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("pagedPermits", qs.listAdminPermits(statusFilter, page, 20));
                model.addAttribute("selectedStatus", statusFilter != null && !statusFilter.isBlank() ? statusFilter.toUpperCase() : "ALL");
            } catch (java.sql.SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("errorMessage", "Unable to load permits.");
            }
            return "admin/permits";
        }
        model.addAttribute("permits", permitService.getAllPermits());
        return "admin/permits";
    }

    @PostMapping("/permits/{id}/revoke")
    @PreAuthorize("hasRole('ADMIN')")
    public String revokePermit(@PathVariable Long id,
                               @RequestParam(value = "reason", required = false) String reason,
                               @AuthenticationPrincipal CustomUserDetails adminUser,
                               RedirectAttributes redirectAttributes) {
        if (queryServiceProvider.getIfAvailable() != null) {
            try {
                var promoted = com.svp.service.PermitService.releasePermit(id, "REVOKED", adminUser.getUserId().intValue());
                String msg = "Permit #" + id + " revoked and slot released.";
                if (promoted.isPresent()) {
                    msg += " Waitlisted application #" + promoted.get() + " promoted to SELECTED (RESERVED).";
                }
                redirectAttributes.addFlashAttribute("successMessage", msg);
            } catch (IllegalArgumentException | IllegalStateException | java.sql.SQLException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return "redirect:/admin/permits";
        }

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
    public String listVendors(@RequestParam(value = "q", required = false) String query,
                              Model model,
                              RedirectAttributes redirectAttributes) {
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Legacy vendor directory is unavailable in MySQL mode. Use Vendor Verification & Exception Review to manage vendors.");
            return "redirect:/admin/dashboard";
        }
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
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Legacy vendor directory is unavailable in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
        try {
            authService.toggleUserStatus(userId, adminUser.getUserId());
            redirectAttributes.addFlashAttribute("successMessage", "Vendor account status updated.");
        } catch (BusinessRuleException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        }
        return "redirect:/admin/vendors";
    }

    @GetMapping("/users")
    public String listUsers(@RequestParam(value = "q", required = false) String query,
                            Model model,
                            RedirectAttributes redirectAttributes) {
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Legacy user and role management is unavailable in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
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
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Legacy user and role management is unavailable in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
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
        if (isMysqlMode()) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Legacy user and role management is unavailable in MySQL mode.");
            return "redirect:/admin/dashboard";
        }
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
        JdbcViolationService jvs = violationServiceProvider.getIfAvailable();
        if (jvs != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("violations", jvs.getAllViolations());
            } catch (java.sql.SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("violations", List.of());
                model.addAttribute("errorMessage", "Unable to load violations.");
            }
            model.addAttribute("fineStatuses", FineStatus.values());
            return "admin/violations";
        }
        model.addAttribute("violations", inspectionService.getAllViolations());
        model.addAttribute("fineStatuses", FineStatus.values());
        return "admin/violations";
    }

    @PostMapping("/violations/{id}/fine-status")
    @PreAuthorize("hasRole('ADMIN')")
    public String updateFineStatus(@PathVariable Long id,
                                   @RequestParam("fineStatus") FineStatus fineStatus,
                                   @AuthenticationPrincipal CustomUserDetails adminUser,
                                   RedirectAttributes redirectAttributes) {
        JdbcViolationService jvs = violationServiceProvider.getIfAvailable();
        if (jvs != null) {
            try {
                jvs.updateFineStatus(id, fineStatus, adminUser.getUserId().intValue());
                redirectAttributes.addFlashAttribute("successMessage",
                        "Violation #" + id + " fine status updated to " + fineStatus.getDisplayName() + ".");
            } catch (BusinessRuleException | com.municipality.vendorpermit.exception.ResourceNotFoundException | java.sql.SQLException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return "redirect:/admin/violations";
        }
        inspectionService.updateFineStatus(id, fineStatus);
        redirectAttributes.addFlashAttribute("successMessage",
                "Violation #" + id + " fine status updated to " + fineStatus.getDisplayName() + ".");
        return "redirect:/admin/violations";
    }

    @GetMapping("/complaints")
    public String listComplaints(Model model) {
        JdbcComplaintService jcs = complaintServiceProvider.getIfAvailable();
        if (jcs != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("complaints", jcs.getAllComplaints());
            } catch (java.sql.SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("complaints", List.of());
                model.addAttribute("errorMessage", "Unable to load complaints.");
            }
            model.addAttribute("complaintStatuses", ComplaintStatus.values());
            return "admin/complaints";
        }
        model.addAttribute("complaints", complaintService.getAllComplaints());
        model.addAttribute("complaintStatuses", ComplaintStatus.values());
        return "admin/complaints";
    }

    @PostMapping("/complaints/{id}/update")
    @PreAuthorize("hasRole('ADMIN')")
    public String updateComplaint(@PathVariable Long id,
                                  @RequestParam("status") String statusRaw,
                                  @RequestParam(value = "adminResponse", required = false) String adminResponse,
                                  @AuthenticationPrincipal CustomUserDetails adminUser,
                                  RedirectAttributes redirectAttributes) {
        ComplaintStatus status;
        try {
            status = ComplaintStatus.valueOf(statusRaw.trim().toUpperCase());
        } catch (IllegalArgumentException | NullPointerException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", "Invalid complaint status: " + statusRaw);
            return "redirect:/admin/complaints";
        }
        JdbcComplaintService jcs = complaintServiceProvider.getIfAvailable();
        if (jcs != null) {
            try {
                jcs.updateComplaint(id, status, adminResponse, adminUser.getUserId().intValue());
                redirectAttributes.addFlashAttribute("successMessage", "Complaint/Appeal #" + id + " updated.");
            } catch (BusinessRuleException | com.municipality.vendorpermit.exception.ResourceNotFoundException | java.sql.SQLException ex) {
                redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            }
            return "redirect:/admin/complaints";
        }
        complaintService.updateComplaint(id, status, adminResponse, adminUser.getUser());
        redirectAttributes.addFlashAttribute("successMessage", "Complaint/Appeal #" + id + " updated.");
        return "redirect:/admin/complaints";
    }

    @GetMapping("/reports")
    public String reports(Model model) {
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (rqs != null) {
            try {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("stats", rqs.getAdminDashboardStats());
                model.addAttribute("zoneRows", rqs.getZoneReportRows());
                model.addAttribute("categoryRows", rqs.getCategoryReportRows());
            } catch (java.sql.SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("stats", Map.of());
                model.addAttribute("zoneRows", List.of());
                model.addAttribute("categoryRows", List.of());
                model.addAttribute("errorMessage", "Unable to load municipal reports.");
            }
            return "admin/reports";
        }
        model.addAttribute("stats", reportService.getAdminDashboardStats());
        model.addAttribute("zoneRows", reportService.getZoneReportRows());
        model.addAttribute("categoryRows", reportService.getCategoryReportRows());
        return "admin/reports";
    }
}
