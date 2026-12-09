package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.Complaint;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ComplaintRepository extends JpaRepository<Complaint, Long> {
    List<Complaint> findByVendorIdOrderByCreatedAtDesc(Long vendorId);
    List<Complaint> findAllByOrderByCreatedAtDesc();
    long countByStatusIn(Collection<ComplaintStatus> statuses);
}
