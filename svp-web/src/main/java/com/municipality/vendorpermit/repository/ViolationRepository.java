package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.Violation;
import com.municipality.vendorpermit.entity.enums.FineStatus;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ViolationRepository extends JpaRepository<Violation, Long> {
    List<Violation> findByVendorIdOrderByRecordedAtDesc(Long vendorId);
    List<Violation> findAllByOrderByRecordedAtDesc();
    long countByFineStatus(FineStatus fineStatus);
    List<Violation> findByInspectedZoneId(Long zoneId);
    List<Violation> findByVendorCategory(VendorCategory category);
}
