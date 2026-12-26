package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Transaction-safe peer-vouching service backed by {@code vendor_vouches}
 * and {@link VendorVerificationService}.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class PeerVouchService {

    private final JdbcTemplate jdbcTemplate;
    private final VendorVerificationService verificationService;

    public PeerVouchService(JdbcTemplate jdbcTemplate, VendorVerificationService verificationService) {
        this.jdbcTemplate = jdbcTemplate;
        this.verificationService = verificationService;
    }

    @Transactional
    public VendorVerificationService.VerificationOutcome vouchForVendor(
            long voucherVendorId,
            String targetVendorCode,
            Integer actorUserId) {
        if (targetVendorCode == null || targetVendorCode.isBlank()) {
            throw new BusinessRuleException("Enter a Vendor ID to vouch for.");
        }

        // 1. Resolve targetVendorId without locking so both rows can be locked in canonical ascending order.
        List<Long> targetIds = jdbcTemplate.queryForList(
                "SELECT vendor_id FROM vendor_profile WHERE LOWER(vendor_code) = LOWER(?)",
                Long.class,
                targetVendorCode.trim()
        );
        if (targetIds.isEmpty()) {
            throw new ResourceNotFoundException("No vendor found with Vendor ID: " + targetVendorCode.trim());
        }
        long targetVendorId = targetIds.get(0);

        if (targetVendorId == voucherVendorId) {
            throw new BusinessRuleException("You cannot vouch for yourself.");
        }

        // 2. Lock both vendor_profile rows in ascending vendor_id order to prevent AB-BA deadlocks.
        long firstId = Math.min(voucherVendorId, targetVendorId);
        long secondId = Math.max(voucherVendorId, targetVendorId);
        List<Map<String, Object>> lockedRows = jdbcTemplate.queryForList(
                "SELECT vendor_id, verification FROM vendor_profile WHERE vendor_id IN (?, ?) ORDER BY vendor_id ASC FOR UPDATE",
                firstId, secondId
        );

        String voucherStatus = null;
        boolean targetFound = false;
        for (Map<String, Object> row : lockedRows) {
            long id = ((Number) row.get("vendor_id")).longValue();
            if (id == voucherVendorId) {
                voucherStatus = String.valueOf(row.get("verification"));
            }
            if (id == targetVendorId) {
                targetFound = true;
            }
        }
        if (voucherStatus == null) {
            throw new ResourceNotFoundException("Voucher vendor profile not found.");
        }
        if (!targetFound) {
            throw new ResourceNotFoundException("No vendor found with Vendor ID: " + targetVendorCode.trim());
        }

        // 3. Recheck authoritative verification status after acquiring both locks.
        if (!"VERIFIED".equals(voucherStatus)) {
            throw new BusinessRuleException("Only verified vendors can vouch for other vendors.");
        }

        Integer existing = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vendor_vouches WHERE voucher_vendor_id = ? AND target_vendor_id = ?",
                Integer.class, voucherVendorId, targetVendorId
        );
        if (existing != null && existing > 0) {
            throw new BusinessRuleException("You have already vouched for this vendor.");
        }

        try {
            jdbcTemplate.update(
                    "INSERT INTO vendor_vouches (voucher_vendor_id, target_vendor_id) VALUES (?, ?)",
                    voucherVendorId, targetVendorId
            );
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessRuleException("You have already vouched for this vendor.");
        }

        verificationService.writeAudit(
                "VENDOR_VOUCH",
                targetVendorId,
                null,
                "VOUCHED",
                actorUserId != null ? actorUserId : (int) voucherVendorId,
                "Peer vouch submitted by verified vendor #" + voucherVendorId,
                null,
                "voucher_vendor_id=" + voucherVendorId
        );

        return verificationService.evaluateVendor(targetVendorId, actorUserId, "PEER_VOUCH");
    }
}
