package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.InspectionLookupResult;
import com.municipality.vendorpermit.dto.ViolationFormDto;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.Violation;
import com.municipality.vendorpermit.entity.enums.FineStatus;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import com.municipality.vendorpermit.entity.enums.ViolationType;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.svp.dao.AuditDao;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC service for inspector permit lookup, field violation recording,
 * vendor violation viewing, and admin fine-status management under
 * {@code mysql-test} and {@code mysql} profiles.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcViolationService {

    public InspectionLookupResult verifyPermit(String permitNumber, Long inspectedZoneId) throws SQLException {
        InspectionLookupResult result = new InspectionLookupResult();
        String trimmed = permitNumber != null ? permitNumber.trim().toUpperCase() : "";
        result.setSearchedPermitNumber(trimmed);

        try (Connection c = Db.get()) {
            Microzone inspectedZone = null;
            if (inspectedZoneId != null) {
                inspectedZone = loadZoneById(c, inspectedZoneId);
                result.setInspectedZone(inspectedZone);
            }

            String sql = """
                    SELECT p.permit_id, p.permit_number, p.slot_id, p.shift, p.start_date, p.end_date, p.status,
                           s.slot_no, z.zone_id, z.code AS zone_code, z.name AS zone_name, z.area,
                           u.user_id, u.full_name, u.phone,
                           vp.vendor_code, vp.category, vp.verification,
                           (vp.photo_data IS NOT NULL AND OCTET_LENGTH(vp.photo_data) > 0) AS has_photo
                    FROM permit p
                    JOIN slot s ON s.slot_id = p.slot_id
                    JOIN zone z ON z.zone_id = s.zone_id
                    JOIN vendor_profile vp ON vp.vendor_id = p.vendor_id
                    JOIN users u ON u.user_id = vp.vendor_id
                    WHERE LOWER(p.permit_number) = LOWER(?)
                    LIMIT 1
                    """;

            Permit permit = null;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, trimmed);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        User u = new User();
                        u.setId(rs.getLong("user_id"));
                        u.setName(rs.getString("full_name"));
                        u.setPhone(rs.getString("phone"));

                        Vendor v = new Vendor();
                        v.setId(u.getId());
                        v.setUser(u);
                        v.setVendorCode(rs.getString("vendor_code"));
                        v.setCategory(mapP1Category(rs.getString("category")));
                        v.setVerificationStatus("VERIFIED".equals(rs.getString("verification"))
                                ? VerificationStatus.FIELD_VERIFIED : VerificationStatus.UNVERIFIED);
                        if (rs.getBoolean("has_photo")) {
                            v.setPhotoData(new byte[]{1});
                        }

                        Microzone mz = new Microzone();
                        mz.setId(rs.getLong("zone_id"));
                        mz.setCode(rs.getString("zone_code") != null ? rs.getString("zone_code") : "Z-" + mz.getId());
                        mz.setName(rs.getString("zone_name"));
                        mz.setArea(rs.getString("area") != null ? rs.getString("area") : mz.getName());

                        permit = new Permit();
                        permit.setId(rs.getLong("permit_id"));
                        permit.setPermitNumber(rs.getString("permit_number"));
                        permit.setVendor(v);
                        permit.setMicrozone(mz);
                        permit.setSpotNumber(rs.getString("slot_no") + " (" + rs.getString("shift") + ")");
                        Date sd = rs.getDate("start_date");
                        Date ed = rs.getDate("end_date");
                        if (sd != null) permit.setIssueDate(sd.toLocalDate());
                        if (ed != null) permit.setExpiryDate(ed.toLocalDate());

                        String rawStatus = rs.getString("status");
                        permit.setStatus(mapPermitStatus(rawStatus));
                    }
                }
            }

            if (permit == null) {
                result.setFound(false);
                result.setValidPermit(false);
                result.setZoneMatches(false);
                result.setSummaryMessage("No permit found with number '" + trimmed + "'.");
                return result;
            }

            result.setFound(true);
            result.setPermit(permit);
            result.setValidPermit(permit.isCurrentlyValid());
            result.setVendorViolations(queryViolations(c, "WHERE v.vendor_id = ?", permit.getVendor().getId()));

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
        }
        return result;
    }

    @PreAuthorize("hasAnyRole('INSPECTOR', 'ADMIN')")
    public long recordViolation(ViolationFormDto dto, int inspectorUserId) throws SQLException {
        if (dto == null || dto.getViolationType() == null) {
            throw new BusinessRuleException("Violation type is required.");
        }
        if (dto.getFineAmount() == null || dto.getFineAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("Fine amount must be zero or positive.");
        }
        String permitNum = dto.getPermitNumber() != null ? dto.getPermitNumber().trim() : "";
        String remarks = dto.getRemarks() != null ? dto.getRemarks().trim() : "";
        if (permitNum.isEmpty()) {
            throw new BusinessRuleException("Permit number is required.");
        }
        if (dto.getInspectedZoneId() == null) {
            throw new BusinessRuleException("Inspected microzone is required.");
        }
        if (remarks.isEmpty() || remarks.length() > 500) {
            throw new BusinessRuleException("Remarks must be between 1 and 500 characters.");
        }

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                long permitId;
                int vendorId;
                String status;
                LocalDate endDate;

                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT permit_id, vendor_id, status, end_date
                        FROM permit
                        WHERE LOWER(permit_number) = LOWER(?)
                        FOR UPDATE
                        """)) {
                    ps.setString(1, permitNum);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new BusinessRuleException("Permit number '" + permitNum + "' was not found in the system.");
                        }
                        permitId = rs.getLong("permit_id");
                        vendorId = rs.getInt("vendor_id");
                        status = rs.getString("status");
                        Date ed = rs.getDate("end_date");
                        endDate = ed != null ? ed.toLocalDate() : null;
                    }
                }

                if (!"ACTIVE".equals(status) || endDate == null || endDate.isBefore(LocalDate.now())) {
                    throw new BusinessRuleException(
                            "Violations can only be recorded against an ACTIVE, non-expired permit (current status: " + status + ").");
                }

                try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM zone WHERE zone_id = ?")) {
                    ps.setLong(1, dto.getInspectedZoneId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Selected microzone not found.");
                        }
                    }
                }

                long violationId;
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO violations
                            (vendor_id, permit_id, inspected_zone_id, recorded_by_user_id, violation_type, fine_amount, fine_status, remarks)
                        VALUES (?, ?, ?, ?, ?, ?, 'UNPAID', ?)
                        """, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, vendorId);
                    ps.setLong(2, permitId);
                    ps.setLong(3, dto.getInspectedZoneId());
                    ps.setInt(4, inspectorUserId);
                    ps.setString(5, dto.getViolationType().name());
                    ps.setBigDecimal(6, dto.getFineAmount());
                    ps.setString(7, remarks);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Failed to retrieve generated violation_id.");
                        }
                        violationId = keys.getLong(1);
                    }
                }

                AuditDao.log(c, "VIOLATION", violationId, null, FineStatus.UNPAID.name(), inspectorUserId,
                        "Recorded " + dto.getViolationType().name() + " (fine " + dto.getFineAmount() + ")");

                c.commit();
                return violationId;
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    public void updateFineStatus(long violationId, FineStatus newStatus, int adminUserId) throws SQLException {
        if (newStatus == null) {
            throw new BusinessRuleException("Fine status is required.");
        }
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                FineStatus oldStatus;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT fine_status FROM violations WHERE violation_id = ? FOR UPDATE")) {
                    ps.setLong(1, violationId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Violation not found: #" + violationId);
                        }
                        oldStatus = FineStatus.valueOf(rs.getString("fine_status"));
                    }
                }

                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE violations
                        SET fine_status = ?,
                            settled_at = CASE WHEN ? IN ('PAID', 'WAIVED') THEN NOW() ELSE NULL END
                        WHERE violation_id = ?
                        """)) {
                    ps.setString(1, newStatus.name());
                    ps.setString(2, newStatus.name());
                    ps.setLong(3, violationId);
                    ps.executeUpdate();
                }

                if (oldStatus != newStatus) {
                    AuditDao.log(c, "VIOLATION", violationId, oldStatus.name(), newStatus.name(),
                            adminUserId, "Fine status updated to " + newStatus.name());
                }

                c.commit();
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    public List<Violation> getViolationsForVendor(long vendorId) throws SQLException {
        try (Connection c = Db.get()) {
            return queryViolations(c, "WHERE v.vendor_id = ?", vendorId);
        }
    }

    public List<Violation> getAllViolations() throws SQLException {
        try (Connection c = Db.get()) {
            return queryViolations(c, "", null);
        }
    }

    private List<Violation> queryViolations(Connection c, String whereClause, Long vendorId) throws SQLException {
        String sql = """
                SELECT v.violation_id, v.vendor_id, v.permit_id, v.inspected_zone_id,
                       v.violation_type, v.fine_amount, v.fine_status, v.remarks, v.recorded_at, v.settled_at,
                       vu.full_name AS vendor_name, vp.vendor_code,
                       iu.user_id AS inspector_id, iu.full_name AS inspector_name,
                       p.permit_number, z.name AS zone_name, z.code AS zone_code
                FROM violations v
                JOIN vendor_profile vp ON vp.vendor_id = v.vendor_id
                JOIN users vu ON vu.user_id = vp.vendor_id
                JOIN users iu ON iu.user_id = v.recorded_by_user_id
                LEFT JOIN permit p ON p.permit_id = v.permit_id
                LEFT JOIN zone z ON z.zone_id = v.inspected_zone_id
                """ + whereClause + "\nORDER BY v.recorded_at DESC, v.violation_id DESC";
        List<Violation> list = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (vendorId != null) {
                ps.setLong(1, vendorId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    User vu = new User();
                    vu.setId(rs.getLong("vendor_id"));
                    vu.setName(rs.getString("vendor_name"));

                    Vendor vendor = new Vendor();
                    vendor.setId(vu.getId());
                    vendor.setUser(vu);
                    vendor.setVendorCode(rs.getString("vendor_code"));

                    User inspector = new User();
                    inspector.setId(rs.getLong("inspector_id"));
                    inspector.setName(rs.getString("inspector_name"));

                    Permit permit = null;
                    long pid = rs.getLong("permit_id");
                    if (!rs.wasNull()) {
                        permit = new Permit();
                        permit.setId(pid);
                        permit.setPermitNumber(rs.getString("permit_number"));
                    }

                    Microzone zone = null;
                    long zid = rs.getLong("inspected_zone_id");
                    if (!rs.wasNull()) {
                        zone = new Microzone();
                        zone.setId(zid);
                        zone.setCode(rs.getString("zone_code") != null ? rs.getString("zone_code") : "Z-" + zid);
                        zone.setName(rs.getString("zone_name"));
                    }

                    Violation item = new Violation();
                    item.setId(rs.getLong("violation_id"));
                    item.setVendor(vendor);
                    item.setPermit(permit);
                    item.setInspectedZone(zone);
                    item.setRecordedBy(inspector);
                    item.setViolationType(ViolationType.valueOf(rs.getString("violation_type")));
                    item.setFineAmount(rs.getBigDecimal("fine_amount"));
                    item.setFineStatus(FineStatus.valueOf(rs.getString("fine_status")));
                    item.setRemarks(rs.getString("remarks"));
                    Timestamp rec = rs.getTimestamp("recorded_at");
                    if (rec != null) item.setRecordedAt(rec.toLocalDateTime());
                    Timestamp set = rs.getTimestamp("settled_at");
                    if (set != null) item.setSettledAt(set.toLocalDateTime());
                    list.add(item);
                }
            }
        }
        return list;
    }

    private static Microzone loadZoneById(Connection c, long zoneId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT zone_id, code, name, area FROM zone WHERE zone_id = ?")) {
            ps.setLong(1, zoneId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Microzone mz = new Microzone();
                mz.setId(rs.getLong("zone_id"));
                mz.setCode(rs.getString("code") != null ? rs.getString("code") : "Z-" + mz.getId());
                mz.setName(rs.getString("name"));
                mz.setArea(rs.getString("area") != null ? rs.getString("area") : mz.getName());
                return mz;
            }
        }
    }

    private static PermitStatus mapPermitStatus(String raw) {
        if ("ACTIVE".equals(raw)) return PermitStatus.ACTIVE;
        if ("EXPIRED".equals(raw)) return PermitStatus.EXPIRED;
        return PermitStatus.REVOKED;
    }

    private static VendorCategory mapP1Category(String cat) {
        if (cat == null) return VendorCategory.OTHER;
        String lower = cat.toLowerCase();
        if (lower.contains("vegetable")) return VendorCategory.VEGETABLES;
        if (lower.contains("fruit")) return VendorCategory.FRUITS;
        if (lower.contains("food") || lower.contains("beverage") || lower.contains("tea") || lower.contains("snack")) {
            return VendorCategory.FOOD;
        }
        if (lower.contains("cloth") || lower.contains("garment")) return VendorCategory.CLOTHING;
        if (lower.contains("flower")) return VendorCategory.FLOWERS;
        return VendorCategory.OTHER;
    }

    private static void rollbackQuietly(Connection c, Throwable primary) {
        try {
            c.rollback();
        } catch (SQLException rbEx) {
            primary.addSuppressed(rbEx);
        }
    }
}
