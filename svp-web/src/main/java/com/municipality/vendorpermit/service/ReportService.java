package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.CategoryReportRow;
import com.municipality.vendorpermit.dto.ZoneReportRow;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Violation;
import com.municipality.vendorpermit.entity.enums.ApplicationStatus;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import com.municipality.vendorpermit.entity.enums.FineStatus;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.repository.ComplaintRepository;
import com.municipality.vendorpermit.repository.MicrozoneRepository;
import com.municipality.vendorpermit.repository.PermitApplicationRepository;
import com.municipality.vendorpermit.repository.PermitRepository;
import com.municipality.vendorpermit.repository.VendorRepository;
import com.municipality.vendorpermit.repository.ViolationRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ReportService {

    private final VendorRepository vendorRepository;
    private final MicrozoneRepository microzoneRepository;
    private final PermitApplicationRepository applicationRepository;
    private final PermitRepository permitRepository;
    private final ViolationRepository violationRepository;
    private final ComplaintRepository complaintRepository;
    private final PermitService permitService;

    public ReportService(VendorRepository vendorRepository,
                         MicrozoneRepository microzoneRepository,
                         PermitApplicationRepository applicationRepository,
                         PermitRepository permitRepository,
                         ViolationRepository violationRepository,
                         ComplaintRepository complaintRepository,
                         PermitService permitService) {
        this.vendorRepository = vendorRepository;
        this.microzoneRepository = microzoneRepository;
        this.applicationRepository = applicationRepository;
        this.permitRepository = permitRepository;
        this.violationRepository = violationRepository;
        this.complaintRepository = complaintRepository;
        this.permitService = permitService;
    }

    public Map<String, Object> getAdminDashboardStats() {
        permitService.refreshExpiredPermits();

        long totalVendors = vendorRepository.count();
        long pendingApps = applicationRepository.countByStatus(ApplicationStatus.PENDING);
        long waitlistedApps = applicationRepository.countByStatus(ApplicationStatus.WAITLISTED);
        long activePermits = permitRepository.countByStatus(PermitStatus.ACTIVE);
        long totalViolations = violationRepository.count();
        long unpaidFines = violationRepository.countByFineStatus(FineStatus.UNPAID);
        long openComplaints = complaintRepository.countByStatusIn(
                List.of(ComplaintStatus.OPEN, ComplaintStatus.IN_REVIEW));

        int totalCapacity = microzoneRepository.findAll().stream()
                .mapToInt(Microzone::getCapacity)
                .sum();
        int occupancyPercent = totalCapacity > 0
                ? (int) Math.min(100, Math.round((activePermits * 100.0) / totalCapacity))
                : 0;

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalVendors", totalVendors);
        stats.put("pendingApps", pendingApps);
        stats.put("waitlistedApps", waitlistedApps);
        stats.put("activePermits", activePermits);
        stats.put("totalCapacity", totalCapacity);
        stats.put("occupancyPercent", occupancyPercent);
        stats.put("totalViolations", totalViolations);
        stats.put("unpaidFines", unpaidFines);
        stats.put("openComplaints", openComplaints);
        return stats;
    }

    public List<ZoneReportRow> getZoneReportRows() {
        permitService.refreshExpiredPermits();
        List<Microzone> zones = microzoneRepository.findAllByOrderByNameAsc();
        List<ZoneReportRow> rows = new ArrayList<>();

        for (Microzone zone : zones) {
            long active = permitRepository.countByMicrozoneIdAndStatus(zone.getId(), PermitStatus.ACTIVE);
            int pct = zone.getCapacity() > 0
                    ? (int) Math.min(100, Math.round((active * 100.0) / zone.getCapacity()))
                    : 0;
            long waitlisted = applicationRepository.countByPreferredZoneIdAndStatus(
                    zone.getId(), ApplicationStatus.WAITLISTED);
            List<Violation> zoneViolations = violationRepository.findByInspectedZoneId(zone.getId());
            BigDecimal fines = zoneViolations.stream()
                    .map(Violation::getFineAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            rows.add(new ZoneReportRow(zone, active, pct, waitlisted, zoneViolations.size(), fines));
        }
        return rows;
    }

    public List<CategoryReportRow> getCategoryReportRows() {
        permitService.refreshExpiredPermits();
        List<CategoryReportRow> rows = new ArrayList<>();
        List<ApplicationStatus> openStatuses = List.of(ApplicationStatus.PENDING, ApplicationStatus.WAITLISTED);

        for (VendorCategory category : VendorCategory.values()) {
            long vendorCount = vendorRepository.countByCategory(category);
            long activePermits = permitRepository.countByVendorCategoryAndStatus(category, PermitStatus.ACTIVE);
            long pendingOrWaitlisted = applicationRepository.countByVendorCategoryAndStatusIn(category, openStatuses);
            List<Violation> violations = violationRepository.findByVendorCategory(category);
            BigDecimal fines = violations.stream()
                    .map(Violation::getFineAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            rows.add(new CategoryReportRow(category, vendorCount, activePermits,
                    pendingOrWaitlisted, violations.size(), fines));
        }
        return rows;
    }
}
