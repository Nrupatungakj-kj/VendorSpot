package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.PermitApplication;
import com.municipality.vendorpermit.entity.enums.ApplicationStatus;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface PermitApplicationRepository extends JpaRepository<PermitApplication, Long> {
    List<PermitApplication> findByVendorIdOrderBySubmittedAtDesc(Long vendorId);
    boolean existsByVendorIdAndStatusIn(Long vendorId, Collection<ApplicationStatus> statuses);
    List<PermitApplication> findAllByOrderBySubmittedAtDesc();
    List<PermitApplication> findByPreferredZoneIdAndStatusOrderBySubmittedAtAsc(Long zoneId, ApplicationStatus status);
    long countByStatus(ApplicationStatus status);
    long countByPreferredZoneIdAndStatus(Long zoneId, ApplicationStatus status);
    long countByVendorCategoryAndStatusIn(VendorCategory category, Collection<ApplicationStatus> statuses);
}
