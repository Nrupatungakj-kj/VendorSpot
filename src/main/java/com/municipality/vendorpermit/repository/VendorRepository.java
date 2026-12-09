package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VendorRepository extends JpaRepository<Vendor, Long> {
    Optional<Vendor> findByUserId(Long userId);
    Optional<Vendor> findByUserEmailIgnoreCase(String email);
    Optional<Vendor> findByVendorCodeIgnoreCase(String vendorCode);
    boolean existsByVendorCodeIgnoreCase(String vendorCode);
    boolean existsByIdNumberIgnoreCase(String idNumber);
    List<Vendor> findAllByOrderByRegisteredAtDesc();
    long countByCategory(VendorCategory category);
}
