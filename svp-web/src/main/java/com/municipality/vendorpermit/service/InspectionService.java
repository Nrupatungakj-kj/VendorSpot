package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.InspectionLookupResult;
import com.municipality.vendorpermit.dto.ViolationFormDto;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Violation;
import com.municipality.vendorpermit.entity.enums.FineStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.repository.MicrozoneRepository;
import com.municipality.vendorpermit.repository.PermitRepository;
import com.municipality.vendorpermit.repository.ViolationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class InspectionService {

    private final PermitRepository permitRepository;
    private final MicrozoneRepository microzoneRepository;
    private final ViolationRepository violationRepository;
    private final PermitService permitService;

    public InspectionService(PermitRepository permitRepository,
                             MicrozoneRepository microzoneRepository,
                             ViolationRepository violationRepository,
                             PermitService permitService) {
        this.permitRepository = permitRepository;
        this.microzoneRepository = microzoneRepository;
        this.violationRepository = violationRepository;
        this.permitService = permitService;
    }

    public InspectionLookupResult verifyPermit(String permitNumber, Long inspectedZoneId) {
        permitService.refreshExpiredPermits();

        InspectionLookupResult result = new InspectionLookupResult();
        String trimmed = permitNumber != null ? permitNumber.trim().toUpperCase() : "";
        result.setSearchedPermitNumber(trimmed);

        Microzone inspectedZone = null;
        if (inspectedZoneId != null) {
            inspectedZone = microzoneRepository.findById(inspectedZoneId).orElse(null);
            result.setInspectedZone(inspectedZone);
        }

        Optional<Permit> permitOpt = permitRepository.findByPermitNumberIgnoreCase(trimmed);
        if (permitOpt.isEmpty()) {
            result.setFound(false);
            result.setValidPermit(false);
            result.setZoneMatches(false);
            result.setSummaryMessage("No permit found with number '" + trimmed + "'.");
            return result;
        }

        Permit permit = permitOpt.get();
        result.setFound(true);
        result.setPermit(permit);
        result.setValidPermit(permit.isCurrentlyValid());
        result.setVendorViolations(violationRepository.findByVendorIdOrderByRecordedAtDesc(permit.getVendor().getId()));

        boolean zoneMatch = inspectedZone != null && permit.getMicrozone().getId().equals(inspectedZone.getId());
        result.setZoneMatches(zoneMatch);

        if (!permit.isCurrentlyValid()) {
            result.setSummaryMessage("INVALID PERMIT: Status is " + permit.getStatus().getDisplayName()
                    + " (Expiry: " + permit.getExpiryDate() + ").");
        } else if (inspectedZone == null) {
            result.setSummaryMessage("VALID PERMIT: Active until " + permit.getExpiryDate()
                    + ". Select an inspection microzone to verify zone match.");
        } else if (zoneMatch) {
            result.setSummaryMessage("VERIFIED & ZONE MATCHED: Valid permit operating in allotted microzone '"
                    + permit.getMicrozone().getName() + "' (Spot " + permit.getSpotNumber() + ").");
        } else {
            result.setSummaryMessage("ZONE MISMATCH: Permit is valid for '"
                    + permit.getMicrozone().getName() + "' (" + permit.getSpotNumber()
                    + "), NOT '" + inspectedZone.getName() + "'.");
        }

        return result;
    }

    @Transactional
    public Violation recordViolation(ViolationFormDto dto, User inspector) {
        permitService.refreshExpiredPermits();

        String permitNum = dto.getPermitNumber().trim();
        Permit permit = permitRepository.findByPermitNumberIgnoreCase(permitNum)
                .orElseThrow(() -> new BusinessRuleException("Permit number '" + permitNum + "' was not found in the system."));

        Microzone inspectedZone = microzoneRepository.findById(dto.getInspectedZoneId())
                .orElseThrow(() -> new ResourceNotFoundException("Selected microzone not found."));

        Violation violation = new Violation();
        violation.setVendor(permit.getVendor());
        violation.setPermit(permit);
        violation.setInspectedZone(inspectedZone);
        violation.setRecordedBy(inspector);
        violation.setViolationType(dto.getViolationType());
        violation.setFineAmount(dto.getFineAmount());
        violation.setFineStatus(FineStatus.UNPAID);
        violation.setRemarks(dto.getRemarks().trim());

        return violationRepository.save(violation);
    }

    @Transactional
    public void updateFineStatus(Long violationId, FineStatus status) {
        Violation violation = violationRepository.findById(violationId)
                .orElseThrow(() -> new ResourceNotFoundException("Violation record not found."));
        violation.setFineStatus(status);
        if (status == FineStatus.PAID || status == FineStatus.WAIVED) {
            violation.setSettledAt(LocalDateTime.now());
        } else {
            violation.setSettledAt(null);
        }
        violationRepository.save(violation);
    }

    public List<Violation> getAllViolations() {
        return violationRepository.findAllByOrderByRecordedAtDesc();
    }

    public List<Violation> getViolationsForVendor(Long vendorId) {
        return violationRepository.findByVendorIdOrderByRecordedAtDesc(vendorId);
    }
}
