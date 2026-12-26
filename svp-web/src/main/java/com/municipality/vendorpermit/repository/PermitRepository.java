package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PermitRepository extends JpaRepository<Permit, Long> {
    Optional<Permit> findByPermitNumberIgnoreCase(String permitNumber);
    Optional<Permit> findByVendorIdAndStatus(Long vendorId, PermitStatus status);
    List<Permit> findByVendorIdOrderByIssueDateDesc(Long vendorId);
    boolean existsByVendorIdAndStatus(Long vendorId, PermitStatus status);
    long countByMicrozoneIdAndStatus(Long zoneId, PermitStatus status);
    List<Permit> findByMicrozoneIdAndStatus(Long zoneId, PermitStatus status);
    long countByStatus(PermitStatus status);
    List<Permit> findByStatusAndExpiryDateBefore(PermitStatus status, LocalDate date);
    long countByVendorCategoryAndStatus(VendorCategory category, PermitStatus status);
    List<Permit> findAllByOrderByIssueDateDesc();
}
