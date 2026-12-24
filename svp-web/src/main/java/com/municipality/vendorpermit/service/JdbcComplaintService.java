package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.ComplaintFormDto;
import com.municipality.vendorpermit.entity.Complaint;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import com.municipality.vendorpermit.entity.enums.ComplaintType;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.svp.dao.AuditDao;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC service for vendor complaints and municipal admin review
 * backed by the web-owned {@code complaints} table and P1 {@code audit_log}.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcComplaintService {

    public long submitComplaint(long vendorId, ComplaintFormDto dto) throws SQLException {
        if (dto == null || dto.getType() == null) {
            throw new BusinessRuleException("Complaint type is required.");
        }
        String subject = dto.getSubject() != null ? dto.getSubject().trim() : "";
        String description = dto.getDescription() != null ? dto.getDescription().trim() : "";
        if (subject.isEmpty() || subject.length() > 150) {
            throw new BusinessRuleException("Subject must be between 1 and 150 characters.");
        }
        if (description.isEmpty() || description.length() > 1000) {
            throw new BusinessRuleException("Description must be between 1 and 1000 characters.");
        }

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement chk = c.prepareStatement(
                        "SELECT 1 FROM vendor_profile WHERE vendor_id = ?")) {
                    chk.setLong(1, vendorId);
                    try (ResultSet rs = chk.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Vendor profile not found.");
                        }
                    }
                }

                long complaintId;
                try (PreparedStatement ps = c.prepareStatement("""
                        INSERT INTO complaints (vendor_id, type, subject, description, status)
                        VALUES (?, ?, ?, ?, 'OPEN')
                        """, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setLong(1, vendorId);
                    ps.setString(2, dto.getType().name());
                    ps.setString(3, subject);
                    ps.setString(4, description);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Failed to retrieve generated complaint_id.");
                        }
                        complaintId = keys.getLong(1);
                    }
                }

                AuditDao.log(c, "COMPLAINT", complaintId, null, ComplaintStatus.OPEN.name(),
                        (int) vendorId, "Complaint submitted: " + dto.getType().name());

                c.commit();
                return complaintId;
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    public void updateComplaint(long complaintId,
                                ComplaintStatus newStatus,
                                String adminResponse,
                                int adminUserId) throws SQLException {
        if (newStatus == null) {
            throw new BusinessRuleException("Complaint status is required.");
        }
        String cleanResponse = (adminResponse != null && !adminResponse.isBlank()) ? adminResponse.trim() : null;
        if (cleanResponse != null && cleanResponse.length() > 800) {
            throw new BusinessRuleException("Admin response cannot exceed 800 characters.");
        }

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                ComplaintStatus oldStatus;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT status FROM complaints WHERE complaint_id = ? FOR UPDATE")) {
                    ps.setLong(1, complaintId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Complaint/Appeal not found: #" + complaintId);
                        }
                        oldStatus = ComplaintStatus.valueOf(rs.getString("status"));
                    }
                }

                if (newStatus == ComplaintStatus.OPEN
                        && (oldStatus == ComplaintStatus.RESOLVED || oldStatus == ComplaintStatus.DISMISSED)) {
                    throw new BusinessRuleException("Cannot reopen a complaint that is already " + oldStatus.name() + ".");
                }

                try (PreparedStatement ps = c.prepareStatement("""
                        UPDATE complaints
                        SET status = ?,
                            admin_response = COALESCE(?, admin_response),
                            resolved_by_user_id = ?
                        WHERE complaint_id = ?
                        """)) {
                    ps.setString(1, newStatus.name());
                    ps.setString(2, cleanResponse);
                    ps.setInt(3, adminUserId);
                    ps.setLong(4, complaintId);
                    ps.executeUpdate();
                }

                AuditDao.log(c, "COMPLAINT", complaintId, oldStatus.name(), newStatus.name(),
                        adminUserId, cleanResponse != null ? cleanResponse : "Status updated to " + newStatus.name());

                c.commit();
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    public List<Complaint> getComplaintsForVendor(long vendorId) throws SQLException {
        return queryComplaints("WHERE c.vendor_id = ?", vendorId);
    }

    public List<Complaint> getAllComplaints() throws SQLException {
        return queryComplaints("", null);
    }

    private List<Complaint> queryComplaints(String whereClause, Long vendorId) throws SQLException {
        String sql = """
                SELECT c.complaint_id, c.vendor_id, c.type, c.subject, c.description,
                       c.status, c.admin_response, c.created_at, c.updated_at,
                       u.full_name, u.email, vp.vendor_code
                FROM complaints c
                JOIN vendor_profile vp ON vp.vendor_id = c.vendor_id
                JOIN users u ON u.user_id = vp.vendor_id
                """ + whereClause + "\nORDER BY c.created_at DESC, c.complaint_id DESC";
        List<Complaint> list = new ArrayList<>();
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (vendorId != null) {
                ps.setLong(1, vendorId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    User u = new User();
                    u.setId(rs.getLong("vendor_id"));
                    u.setName(rs.getString("full_name"));
                    u.setEmail(rs.getString("email"));

                    Vendor v = new Vendor();
                    v.setId(u.getId());
                    v.setUser(u);
                    v.setVendorCode(rs.getString("vendor_code"));

                    Complaint item = new Complaint();
                    item.setId(rs.getLong("complaint_id"));
                    item.setVendor(v);
                    item.setType(ComplaintType.valueOf(rs.getString("type")));
                    item.setSubject(rs.getString("subject"));
                    item.setDescription(rs.getString("description"));
                    item.setStatus(ComplaintStatus.valueOf(rs.getString("status")));
                    item.setAdminResponse(rs.getString("admin_response"));
                    Timestamp created = rs.getTimestamp("created_at");
                    if (created != null) item.setCreatedAt(created.toLocalDateTime());
                    Timestamp updated = rs.getTimestamp("updated_at");
                    if (updated != null) item.setUpdatedAt(updated.toLocalDateTime());
                    list.add(item);
                }
            }
        }
        return list;
    }

    private static void rollbackQuietly(Connection c, Throwable primary) {
        try {
            c.rollback();
        } catch (SQLException rbEx) {
            primary.addSuppressed(rbEx);
        }
    }
}
