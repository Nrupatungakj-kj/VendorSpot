package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.ComplaintFormDto;
import com.municipality.vendorpermit.entity.Complaint;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.repository.ComplaintRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ComplaintService {

    private final ComplaintRepository complaintRepository;

    public ComplaintService(ComplaintRepository complaintRepository) {
        this.complaintRepository = complaintRepository;
    }

    @Transactional
    public Complaint submitComplaint(Vendor vendor, ComplaintFormDto dto) {
        Complaint complaint = new Complaint();
        complaint.setVendor(vendor);
        complaint.setType(dto.getType());
        complaint.setSubject(dto.getSubject().trim());
        complaint.setDescription(dto.getDescription().trim());
        complaint.setStatus(ComplaintStatus.OPEN);
        return complaintRepository.save(complaint);
    }

    @Transactional
    public Complaint updateComplaint(Long id, ComplaintStatus status, String adminResponse, User admin) {
        Complaint complaint = complaintRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Complaint/Appeal not found."));
        complaint.setStatus(status);
        if (adminResponse != null && !adminResponse.isBlank()) {
            complaint.setAdminResponse(adminResponse.trim());
        }
        complaint.setResolvedBy(admin);
        return complaintRepository.save(complaint);
    }

    public List<Complaint> getComplaintsForVendor(Long vendorId) {
        return complaintRepository.findByVendorIdOrderByCreatedAtDesc(vendorId);
    }

    public List<Complaint> getAllComplaints() {
        return complaintRepository.findAllByOrderByCreatedAtDesc();
    }
}
