package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.VendorVouch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VendorVouchRepository extends JpaRepository<VendorVouch, Long> {
    boolean existsByVoucherVendorIdAndTargetVendorId(Long voucherVendorId, Long targetVendorId);
    long countByTargetVendorId(Long targetVendorId);
    List<VendorVouch> findByTargetVendorId(Long targetVendorId);
}
