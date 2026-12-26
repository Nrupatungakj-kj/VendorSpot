package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.PermitApplication;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.ApplicationStatus;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.repository.MicrozoneRepository;
import com.municipality.vendorpermit.repository.PermitApplicationRepository;
import com.municipality.vendorpermit.repository.PermitRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class PermitService {

    private static final List<ApplicationStatus> ACTIVE_PIPELINE_STATUSES =
            List.of(ApplicationStatus.PENDING, ApplicationStatus.WAITLISTED);

    private final PermitRepository permitRepository;
    private final PermitApplicationRepository applicationRepository;
    private final MicrozoneRepository microzoneRepository;
    private final FileStorageService fileStorageService;

    public PermitService(PermitRepository permitRepository,
                         PermitApplicationRepository applicationRepository,
                         MicrozoneRepository microzoneRepository,
                         FileStorageService fileStorageService) {
        this.permitRepository = permitRepository;
        this.applicationRepository = applicationRepository;
        this.microzoneRepository = microzoneRepository;
        this.fileStorageService = fileStorageService;
    }

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public int refreshExpiredPermits() {
        List<Permit> expired = permitRepository.findByStatusAndExpiryDateBefore(
                PermitStatus.ACTIVE, LocalDate.now());
        if (expired.isEmpty()) {
            return 0;
        }
        Set<Long> affectedZoneIds = new HashSet<>();
        for (Permit permit : expired) {
            permit.setStatus(PermitStatus.EXPIRED);
            permitRepository.save(permit);
            if (permit.getApplication() != null) {
                PermitApplication app = permit.getApplication();
                app.setStatus(ApplicationStatus.EXPIRED);
                applicationRepository.save(app);
            }
            affectedZoneIds.add(permit.getMicrozone().getId());
        }
        for (Long zoneId : affectedZoneIds) {
            promoteWaitlistForZone(zoneId);
        }
        return expired.size();
    }

    @Transactional
    public PermitApplication submitApplication(Vendor vendor, Long preferredZoneId,
                                                 String stallDetails, MultipartFile document) {
        refreshExpiredPermits();

        if (!vendor.getUser().isEnabled()) {
            throw new BusinessRuleException("Your vendor account is suspended. Contact the municipal office.");
        }
        if (permitRepository.existsByVendorIdAndStatus(vendor.getId(), PermitStatus.ACTIVE)) {
            throw new BusinessRuleException("You already hold an active permit. A vendor can hold only one active permit at a time.");
        }
        if (applicationRepository.existsByVendorIdAndStatusIn(vendor.getId(), ACTIVE_PIPELINE_STATUSES)) {
            throw new BusinessRuleException("You already have a pending or waitlisted application under review.");
        }

        Microzone zone = microzoneRepository.findById(preferredZoneId)
                .orElseThrow(() -> new ResourceNotFoundException("Selected microzone was not found."));
        if (zone.getStatus() != ZoneStatus.ACTIVE) {
            throw new BusinessRuleException("Selected microzone '" + zone.getName() + "' is not currently active for applications.");
        }
        if (!zone.getAllowedCategories().contains(vendor.getCategory())) {
            throw new BusinessRuleException("Your category (" + vendor.getCategory().getDisplayName()
                    + ") is not permitted in microzone '" + zone.getName() + "'.");
        }

        PermitApplication application = new PermitApplication();
        application.setVendor(vendor);
        application.setPreferredZone(zone);
        application.setStallDetails(stallDetails.trim());

        byte[] docBytes = fileStorageService.readDocumentBytes(document);
        if (docBytes != null && docBytes.length > 0) {
            application.setDocumentOriginalName(document.getOriginalFilename() != null
                    ? document.getOriginalFilename() : "document");
            application.setDocumentContentType(fileStorageService.extractContentType(
                    document, "application/octet-stream"));
            application.setDocumentData(docBytes);
        }

        application.setStatus(ApplicationStatus.PENDING);
        return applicationRepository.save(application);
    }

    @Transactional
    public String approveApplication(Long applicationId, User admin, String remarks) {
        refreshExpiredPermits();

        PermitApplication application = getApplicationById(applicationId);
        if (application.getStatus() != ApplicationStatus.PENDING
                && application.getStatus() != ApplicationStatus.WAITLISTED) {
            throw new BusinessRuleException("Only Pending or Waitlisted applications can be approved.");
        }

        Vendor vendor = application.getVendor();
        if (permitRepository.existsByVendorIdAndStatus(vendor.getId(), PermitStatus.ACTIVE)) {
            throw new BusinessRuleException("Vendor already holds an active permit. Cannot issue a second active permit.");
        }

        Microzone zone = application.getPreferredZone();
        if (zone.getStatus() != ZoneStatus.ACTIVE) {
            throw new BusinessRuleException("Cannot approve application because microzone '"
                    + zone.getName() + "' is " + zone.getStatus().getDisplayName() + ".");
        }
        if (!zone.getAllowedCategories().contains(vendor.getCategory())) {
            throw new BusinessRuleException("Vendor category is not allowed in microzone '" + zone.getName() + "'.");
        }

        long activeCount = permitRepository.countByMicrozoneIdAndStatus(zone.getId(), PermitStatus.ACTIVE);
        String cleanRemarks = (remarks != null && !remarks.isBlank()) ? remarks.trim() : null;

        if (activeCount < zone.getCapacity()) {
            Permit permit = issuePermitForApplication(application, zone, admin,
                    cleanRemarks != null ? cleanRemarks : "Approved and spot allotted.");
            reindexWaitlist(zone.getId());
            return "Application #" + application.getId() + " approved! Issued permit "
                    + permit.getPermitNumber() + " (Spot " + permit.getSpotNumber() + ").";
        } else {
            application.setStatus(ApplicationStatus.WAITLISTED);
            application.setReviewedAt(LocalDateTime.now());
            application.setReviewedBy(admin);
            application.setAdminRemarks(cleanRemarks != null
                    ? cleanRemarks + " (Placed on waiting list: zone at full capacity)"
                    : "Zone at full capacity (" + activeCount + "/" + zone.getCapacity() + "). Added to waiting list.");
            applicationRepository.save(application);
            reindexWaitlist(zone.getId());
            return "Microzone '" + zone.getName() + "' is at full capacity (" + activeCount + "/"
                    + zone.getCapacity() + "). Application #" + application.getId()
                    + " has been placed on the waiting list (Position #" + application.getWaitlistPosition() + ").";
        }
    }

    @Transactional
    public void waitlistApplication(Long applicationId, User admin, String remarks) {
        PermitApplication application = getApplicationById(applicationId);
        if (application.getStatus() != ApplicationStatus.PENDING) {
            throw new BusinessRuleException("Only Pending applications can be moved to the waiting list.");
        }
        application.setStatus(ApplicationStatus.WAITLISTED);
        application.setReviewedAt(LocalDateTime.now());
        application.setReviewedBy(admin);
        application.setAdminRemarks(remarks != null && !remarks.isBlank()
                ? remarks.trim() : "Placed on microzone waiting list by officer.");
        applicationRepository.save(application);
        reindexWaitlist(application.getPreferredZone().getId());
    }

    @Transactional
    public void rejectApplication(Long applicationId, User admin, String remarks) {
        PermitApplication application = getApplicationById(applicationId);
        if (application.getStatus() != ApplicationStatus.PENDING
                && application.getStatus() != ApplicationStatus.WAITLISTED) {
            throw new BusinessRuleException("Only Pending or Waitlisted applications can be rejected.");
        }
        if (remarks == null || remarks.isBlank()) {
            throw new BusinessRuleException("Please provide remarks explaining the rejection reason.");
        }
        application.setStatus(ApplicationStatus.REJECTED);
        application.setWaitlistPosition(null);
        application.setReviewedAt(LocalDateTime.now());
        application.setReviewedBy(admin);
        application.setAdminRemarks(remarks.trim());
        applicationRepository.save(application);
        reindexWaitlist(application.getPreferredZone().getId());
    }

    @Transactional
    public int promoteWaitlistForZone(Long zoneId) {
        Microzone zone = microzoneRepository.findById(zoneId).orElse(null);
        if (zone == null || zone.getStatus() != ZoneStatus.ACTIVE) {
            return 0;
        }

        int promoted = 0;
        long activeCount = permitRepository.countByMicrozoneIdAndStatus(zoneId, PermitStatus.ACTIVE);
        List<PermitApplication> waitlist = applicationRepository
                .findByPreferredZoneIdAndStatusOrderBySubmittedAtAsc(zoneId, ApplicationStatus.WAITLISTED);

        for (PermitApplication candidate : waitlist) {
            if (activeCount >= zone.getCapacity()) {
                break;
            }
            Vendor vendor = candidate.getVendor();
            if (!vendor.getUser().isEnabled()) {
                continue;
            }
            if (permitRepository.existsByVendorIdAndStatus(vendor.getId(), PermitStatus.ACTIVE)) {
                candidate.setStatus(ApplicationStatus.REJECTED);
                candidate.setWaitlistPosition(null);
                candidate.setReviewedAt(LocalDateTime.now());
                candidate.setAdminRemarks("Removed from waiting list: vendor already holds an active permit.");
                applicationRepository.save(candidate);
                continue;
            }
            if (!zone.getAllowedCategories().contains(vendor.getCategory())) {
                continue;
            }

            issuePermitForApplication(candidate, zone, candidate.getReviewedBy(),
                    "Auto-promoted from waiting list when a spot opened in " + zone.getName() + ".");
            activeCount++;
            promoted++;
        }

        reindexWaitlist(zoneId);
        return promoted;
    }

    @Transactional
    public Permit renewPermit(Long permitId, Vendor vendor) {
        refreshExpiredPermits();

        Permit permit = getPermitById(permitId);
        if (!permit.getVendor().getId().equals(vendor.getId())) {
            throw new BusinessRuleException("You can only renew your own permit.");
        }
        if (permit.getStatus() != PermitStatus.ACTIVE || permit.getExpiryDate().isBefore(LocalDate.now())) {
            throw new BusinessRuleException("Only active, non-expired permits can be renewed. Please submit a new application.");
        }
        if (permit.getMicrozone().getStatus() != ZoneStatus.ACTIVE) {
            throw new BusinessRuleException("Cannot renew permit while microzone '"
                    + permit.getMicrozone().getName() + "' is " + permit.getMicrozone().getStatus().getDisplayName() + ".");
        }

        LocalDate today = LocalDate.now();
        LocalDate newExpiry = !permit.getExpiryDate().isAfter(today.plusDays(90))
                ? permit.getExpiryDate().plusYears(1)
                : today.plusYears(1);

        permit.setExpiryDate(newExpiry);
        permit.setRenewalCount(permit.getRenewalCount() + 1);
        permit.setLastRenewedAt(LocalDateTime.now());
        return permitRepository.save(permit);
    }

    @Transactional
    public int revokePermit(Long permitId, String reason) {
        Permit permit = getPermitById(permitId);
        if (permit.getStatus() != PermitStatus.ACTIVE) {
            throw new BusinessRuleException("Only active permits can be revoked.");
        }
        permit.setStatus(PermitStatus.REVOKED);
        permit.setRevocationReason(reason != null && !reason.isBlank()
                ? reason.trim() : "Revoked by municipal administration.");
        permitRepository.save(permit);
        return promoteWaitlistForZone(permit.getMicrozone().getId());
    }

    @Transactional
    public int surrenderPermit(Long permitId, Vendor vendor) {
        Permit permit = getPermitById(permitId);
        if (!permit.getVendor().getId().equals(vendor.getId())) {
            throw new BusinessRuleException("You can only surrender your own permit.");
        }
        if (permit.getStatus() != PermitStatus.ACTIVE) {
            throw new BusinessRuleException("Only active permits can be surrendered.");
        }
        permit.setStatus(PermitStatus.REVOKED);
        permit.setRevocationReason("Voluntarily surrendered by vendor.");
        permitRepository.save(permit);
        return promoteWaitlistForZone(permit.getMicrozone().getId());
    }

    private Permit issuePermitForApplication(PermitApplication application, Microzone zone, User reviewer, String remarks) {
        application.setStatus(ApplicationStatus.APPROVED);
        application.setWaitlistPosition(null);
        application.setReviewedAt(LocalDateTime.now());
        if (reviewer != null) {
            application.setReviewedBy(reviewer);
        }
        application.setAdminRemarks(remarks);
        applicationRepository.save(application);

        LocalDate issueDate = LocalDate.now();
        Permit permit = new Permit();
        permit.setPermitNumber(generatePermitNumber());
        permit.setVendor(application.getVendor());
        permit.setMicrozone(zone);
        permit.setSpotNumber(allocateNextSpotNumber(zone));
        permit.setSpotAddress(zone.getAddress());
        permit.setSpotLandmark(zone.getLandmark());
        permit.setSpotLatitude(zone.getLatitude());
        permit.setSpotLongitude(zone.getLongitude());
        permit.setIssueDate(issueDate);
        permit.setExpiryDate(issueDate.plusYears(1));
        permit.setStatus(PermitStatus.ACTIVE);
        permit.setRenewalCount(0);
        permit.setApplication(application);
        return permitRepository.save(permit);
    }

    private String allocateNextSpotNumber(Microzone zone) {
        List<Permit> activePermits = permitRepository.findByMicrozoneIdAndStatus(zone.getId(), PermitStatus.ACTIVE);
        Set<String> usedSpots = new HashSet<>();
        for (Permit p : activePermits) {
            usedSpots.add(p.getSpotNumber());
        }
        for (int i = 1; i <= zone.getCapacity(); i++) {
            String candidate = String.format("%s-%02d", zone.getCode().toUpperCase(), i);
            if (!usedSpots.contains(candidate)) {
                return candidate;
            }
        }
        throw new BusinessRuleException("No available spot numbers in microzone " + zone.getName());
    }

    private String generatePermitNumber() {
        String year = String.valueOf(LocalDate.now().getYear());
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        String candidate = "SVP-" + year + "-" + suffix;
        while (permitRepository.findByPermitNumberIgnoreCase(candidate).isPresent()) {
            suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
            candidate = "SVP-" + year + "-" + suffix;
        }
        return candidate;
    }

    private void reindexWaitlist(Long zoneId) {
        List<PermitApplication> waitlisted = applicationRepository
                .findByPreferredZoneIdAndStatusOrderBySubmittedAtAsc(zoneId, ApplicationStatus.WAITLISTED);
        int pos = 1;
        for (PermitApplication app : waitlisted) {
            app.setWaitlistPosition(pos++);
            applicationRepository.save(app);
        }
    }

    public PermitApplication getApplicationById(Long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Permit application not found (ID: " + id + ")."));
    }

    public Permit getPermitById(Long id) {
        return permitRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Permit not found (ID: " + id + ")."));
    }

    public Optional<Permit> getActivePermitForVendor(Long vendorId) {
        refreshExpiredPermits();
        return permitRepository.findByVendorIdAndStatus(vendorId, PermitStatus.ACTIVE);
    }

    public List<Permit> getPermitsForVendor(Long vendorId) {
        refreshExpiredPermits();
        return permitRepository.findByVendorIdOrderByIssueDateDesc(vendorId);
    }

    public List<PermitApplication> getApplicationsForVendor(Long vendorId) {
        refreshExpiredPermits();
        return applicationRepository.findByVendorIdOrderBySubmittedAtDesc(vendorId);
    }

    public List<PermitApplication> getAllApplications() {
        refreshExpiredPermits();
        return applicationRepository.findAllByOrderBySubmittedAtDesc();
    }

    public List<Permit> getAllPermits() {
        refreshExpiredPermits();
        return permitRepository.findAllByOrderByIssueDateDesc();
    }
}
