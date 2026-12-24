package com.municipality.vendorpermit.controller;

import com.municipality.vendorpermit.dto.InspectionLookupResult;
import com.municipality.vendorpermit.dto.ViolationFormDto;
import com.municipality.vendorpermit.entity.enums.ViolationType;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.security.CustomUserDetails;
import com.municipality.vendorpermit.service.InspectionService;
import com.municipality.vendorpermit.service.JdbcReportQueryService;
import com.municipality.vendorpermit.service.JdbcViolationService;
import com.municipality.vendorpermit.service.MicrozoneService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.sql.SQLException;
import java.util.List;

@Controller
@RequestMapping("/inspector")
public class InspectorController {

    private final InspectionService inspectionService;
    private final MicrozoneService microzoneService;
    private final ObjectProvider<JdbcViolationService> violationServiceProvider;
    private final ObjectProvider<JdbcReportQueryService> reportQueryProvider;

    public InspectorController(InspectionService inspectionService,
                               MicrozoneService microzoneService,
                               ObjectProvider<JdbcViolationService> violationServiceProvider,
                               ObjectProvider<JdbcReportQueryService> reportQueryProvider) {
        this.inspectionService = inspectionService;
        this.microzoneService = microzoneService;
        this.violationServiceProvider = violationServiceProvider;
        this.reportQueryProvider = reportQueryProvider;
    }

    @GetMapping("/dashboard")
    public String dashboard(@RequestParam(value = "permitNumber", required = false) String permitNumber,
                            @RequestParam(value = "zoneId", required = false) Long zoneId,
                            Model model) {
        JdbcViolationService jvs = violationServiceProvider.getIfAvailable();
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (jvs != null && rqs != null) {
            InspectionLookupResult lookupResult = null;
            try {
                if (permitNumber != null && !permitNumber.isBlank()) {
                    lookupResult = jvs.verifyPermit(permitNumber, zoneId);
                }
                model.addAttribute("mysqlMode", true);
                model.addAttribute("zones", rqs.findAllZones());
                model.addAttribute("recentViolations", jvs.getAllViolations());
            } catch (SQLException ex) {
                model.addAttribute("mysqlMode", true);
                model.addAttribute("zones", List.of());
                model.addAttribute("recentViolations", List.of());
                model.addAttribute("errorMessage", "Unable to load inspection data.");
            }
            prepareCommonDashboardModel(permitNumber, zoneId, lookupResult, model);
            return "inspector/dashboard";
        }

        InspectionLookupResult lookupResult = null;
        if (permitNumber != null && !permitNumber.isBlank()) {
            lookupResult = inspectionService.verifyPermit(permitNumber, zoneId);
        }
        model.addAttribute("zones", microzoneService.findAll());
        model.addAttribute("recentViolations", inspectionService.getAllViolations());
        prepareCommonDashboardModel(permitNumber, zoneId, lookupResult, model);
        return "inspector/dashboard";
    }

    @PostMapping("/violations")
    @PreAuthorize("hasAnyRole('INSPECTOR', 'ADMIN')")
    public String recordViolation(@Valid @ModelAttribute("violationForm") ViolationFormDto dto,
                                  BindingResult bindingResult,
                                  @AuthenticationPrincipal CustomUserDetails inspectorUser,
                                  Model model,
                                  RedirectAttributes redirectAttributes) {
        JdbcViolationService jvs = violationServiceProvider.getIfAvailable();
        JdbcReportQueryService rqs = reportQueryProvider.getIfAvailable();
        if (jvs != null && rqs != null) {
            if (bindingResult.hasErrors()) {
                populateMysqlModelForError(dto, model, jvs, rqs);
                return "inspector/dashboard";
            }
            try {
                jvs.recordViolation(dto, inspectorUser.getUserId().intValue());
                redirectAttributes.addFlashAttribute("successMessage",
                        "Violation recorded for permit " + dto.getPermitNumber().trim().toUpperCase()
                                + " (Fine: " + dto.getFineAmount() + ").");
                redirectAttributes.addAttribute("permitNumber", dto.getPermitNumber().trim().toUpperCase());
                redirectAttributes.addAttribute("zoneId", dto.getInspectedZoneId());
                return "redirect:/inspector/dashboard";
            } catch (BusinessRuleException | ResourceNotFoundException | SQLException ex) {
                model.addAttribute("errorMessage", ex.getMessage());
                populateMysqlModelForError(dto, model, jvs, rqs);
                return "inspector/dashboard";
            }
        }

        if (bindingResult.hasErrors()) {
            populateModelForError(dto, model);
            return "inspector/dashboard";
        }
        try {
            inspectionService.recordViolation(dto, inspectorUser.getUser());
            redirectAttributes.addFlashAttribute("successMessage",
                    "Violation recorded for permit " + dto.getPermitNumber().trim().toUpperCase()
                            + " (Fine: " + dto.getFineAmount() + ").");
            redirectAttributes.addAttribute("permitNumber", dto.getPermitNumber().trim().toUpperCase());
            redirectAttributes.addAttribute("zoneId", dto.getInspectedZoneId());
            return "redirect:/inspector/dashboard";
        } catch (BusinessRuleException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            populateModelForError(dto, model);
            return "inspector/dashboard";
        }
    }

    private void prepareCommonDashboardModel(String permitNumber,
                                             Long zoneId,
                                             InspectionLookupResult lookupResult,
                                             Model model) {
        if (!model.containsAttribute("violationForm")) {
            ViolationFormDto form = new ViolationFormDto();
            if (permitNumber != null && !permitNumber.isBlank()) {
                form.setPermitNumber(permitNumber.trim().toUpperCase());
            }
            if (zoneId != null) {
                form.setInspectedZoneId(zoneId);
            }
            model.addAttribute("violationForm", form);
        }
        model.addAttribute("searchedPermitNumber", permitNumber != null ? permitNumber : "");
        model.addAttribute("selectedZoneId", zoneId);
        model.addAttribute("lookupResult", lookupResult);
        model.addAttribute("violationTypes", ViolationType.values());
    }

    private void populateMysqlModelForError(ViolationFormDto dto,
                                            Model model,
                                            JdbcViolationService jvs,
                                            JdbcReportQueryService rqs) {
        InspectionLookupResult lookup = null;
        try {
            if (dto.getPermitNumber() != null && !dto.getPermitNumber().isBlank()) {
                lookup = jvs.verifyPermit(dto.getPermitNumber(), dto.getInspectedZoneId());
            }
            model.addAttribute("zones", rqs.findAllZones());
            model.addAttribute("recentViolations", jvs.getAllViolations());
        } catch (SQLException ignored) {
            model.addAttribute("zones", List.of());
            model.addAttribute("recentViolations", List.of());
        }
        model.addAttribute("mysqlMode", true);
        model.addAttribute("searchedPermitNumber", dto.getPermitNumber() != null ? dto.getPermitNumber() : "");
        model.addAttribute("selectedZoneId", dto.getInspectedZoneId());
        model.addAttribute("lookupResult", lookup);
        model.addAttribute("violationTypes", ViolationType.values());
    }

    private void populateModelForError(ViolationFormDto dto, Model model) {
        InspectionLookupResult lookup = null;
        if (dto.getPermitNumber() != null && !dto.getPermitNumber().isBlank()) {
            lookup = inspectionService.verifyPermit(dto.getPermitNumber(), dto.getInspectedZoneId());
        }
        model.addAttribute("searchedPermitNumber", dto.getPermitNumber() != null ? dto.getPermitNumber() : "");
        model.addAttribute("selectedZoneId", dto.getInspectedZoneId());
        model.addAttribute("lookupResult", lookup);
        model.addAttribute("zones", microzoneService.findAll());
        model.addAttribute("violationTypes", ViolationType.values());
        model.addAttribute("recentViolations", inspectionService.getAllViolations());
    }
}
