package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.svp.dao.AuditDao;
import com.svp.dao.HoldResult;
import com.svp.dao.PermitDao;
import com.svp.dao.SlotDao;
import com.svp.dao.VendorDao;
import com.svp.dao.ZoneCategoryDao;
import com.svp.model.DrawResult;
import com.svp.model.Shift;
import com.svp.model.Vendor;
import com.svp.service.DrawService;
import com.svp.service.WaitlistService;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Coordinates administrative draw execution, approval, rejection, and manual
 * allocation overrides using P1 {@code svp-core} services/DAOs and single-connection
 * explicit JDBC transactions via {@link Db#get()}.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class AdminAllocationService {

    public record ApprovalResult(long applicationId, long permitId, String permitNumber) {}

    public record RejectionResult(long applicationId, long releasedPermitId, Optional<Long> promotedApplicationId) {}

    public record OverrideResult(long applicationId, long oldPermitId, long newPermitId, int newSlotId, Shift newShift) {}

    /**
     * Creates and opens a new allocation window in one JDBC transaction.
     */
    @PreAuthorize("hasRole('ADMIN')")
    public int createOpenWindow(String name, LocalDate permitStart, LocalDate permitEnd, int adminId) throws SQLException {
        String cleanName = (name == null) ? "" : name.trim();
        if (cleanName.isEmpty() || cleanName.length() > 80) {
            throw new BusinessRuleException("Window name must be between 1 and 80 characters.");
        }
        if (permitStart == null || permitEnd == null) {
            throw new BusinessRuleException("Permit start date and end date are required.");
        }
        if (permitEnd.isBefore(permitStart)) {
            throw new BusinessRuleException("Permit end date cannot be before start date.");
        }

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int windowId;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES (?, 'OPEN', ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, cleanName);
                    ps.setDate(2, Date.valueOf(permitStart));
                    ps.setDate(3, Date.valueOf(permitEnd));
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Failed to retrieve generated window_id.");
                        }
                        windowId = keys.getInt(1);
                    }
                }
                AuditDao.log(c, "WINDOW", windowId, null, "OPEN", adminId, "Opened allocation window: " + cleanName);
                c.commit();
                return windowId;
            } catch (SQLException | RuntimeException ex) {
                rollbackQuietly(c, ex);
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /**
     * Delegates draw execution directly to P1 {@link DrawService#runDraw(int, Integer, Long)}.
     * P1 owns the JDBC connection and transaction boundary.
     */
    @PreAuthorize("hasRole('ADMIN')")
    public DrawResult runDraw(int windowId, int adminId, Long seedOrNull) throws SQLException {
        try {
            return DrawService.runDraw(windowId, adminId, seedOrNull);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw new BusinessRuleException(ex.getMessage());
        }
    }

    /**
     * Approves a {@code SELECTED} application and activates its {@code RESERVED} permit
     * in one explicit JDBC transaction.
     */
    @PreAuthorize("hasRole('ADMIN')")
    public ApprovalResult approveSelectedApplication(long applicationId, int adminId, String remarks) throws SQLException {
        String cleanRemarks = (remarks != null && !remarks.isBlank())
                ? remarks.trim() : "Approved by administrator";

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                LockedApp app = lockApplication(c, applicationId);
                if (!"SELECTED".equals(app.status())) {
                    throw new BusinessRuleException("Only SELECTED applications can be approved. Current status: " + app.status());
                }

                LockedPermit permit = lockPermitForApplication(c, applicationId);
                if (permit.vendorId() != app.vendorId()) {
                    throw new BusinessRuleException("Permit vendor mismatch for application #" + applicationId);
                }
                if (!"RESERVED".equals(permit.status())) {
                    throw new BusinessRuleException("Only RESERVED permits can be activated. Current status: " + permit.status());
                }

                String permitNumber = generatePermitNumber(permit.permitId(), permit.startDate());

                int appUpdated;
                try (PreparedStatement ps = c.prepareStatement(
                        """
                        UPDATE application
                        SET status = 'APPROVED',
                            reviewed_at = NOW(),
                            reviewed_by_user_id = ?,
                            admin_remarks = ?
                        WHERE app_id = ? AND status = 'SELECTED'
                        """)) {
                    ps.setInt(1, adminId);
                    ps.setString(2, cleanRemarks);
                    ps.setLong(3, applicationId);
                    appUpdated = ps.executeUpdate();
                }
                if (appUpdated != 1) {
                    throw new BusinessRuleException("Application #" + applicationId + " could not be approved (concurrent state change).");
                }

                int permitUpdated;
                try (PreparedStatement ps = c.prepareStatement(
                        """
                        UPDATE permit
                        SET status = 'ACTIVE',
                            permit_number = COALESCE(permit_number, ?)
                        WHERE permit_id = ? AND status = 'RESERVED'
                        """)) {
                    ps.setString(1, permitNumber);
                    ps.setLong(2, permit.permitId());
                    permitUpdated = ps.executeUpdate();
                }
                if (permitUpdated != 1) {
                    throw new BusinessRuleException("Permit #" + permit.permitId() + " could not be activated (concurrent state change).");
                }

                AuditDao.log(c, "APPLICATION", applicationId, "SELECTED", "APPROVED", adminId, cleanRemarks);
                AuditDao.log(c, "PERMIT", permit.permitId(), "RESERVED", "ACTIVE", adminId,
                        "Permit " + permitNumber + " activated on admin approval.");

                c.commit();
                return new ApprovalResult(applicationId, permit.permitId(), permitNumber);
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    /**
     * Rejects a {@code SELECTED} application, cancels its {@code RESERVED} permit,
     * and atomically promotes the next waitlisted vendor via {@link WaitlistService#promoteForSlot}.
     */
    @PreAuthorize("hasRole('ADMIN')")
    public RejectionResult rejectSelectedApplication(long applicationId, int adminId, String reason) throws SQLException {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("A rejection reason is required.");
        }
        String cleanReason = reason.trim();

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                LockedApp app = lockApplication(c, applicationId);
                if (!"SELECTED".equals(app.status())) {
                    throw new BusinessRuleException("Only SELECTED applications can be rejected. Current status: " + app.status());
                }

                LockedPermit permit = lockPermitForApplication(c, applicationId);
                if (permit.vendorId() != app.vendorId()) {
                    throw new BusinessRuleException("Permit vendor mismatch for application #" + applicationId);
                }
                if (!"RESERVED".equals(permit.status())) {
                    throw new BusinessRuleException("Only RESERVED permits can be released on rejection. Current status: " + permit.status());
                }

                int appUpdated;
                try (PreparedStatement ps = c.prepareStatement(
                        """
                        UPDATE application
                        SET status = 'REJECTED',
                            reason_text = ?,
                            reviewed_at = NOW(),
                            reviewed_by_user_id = ?,
                            admin_remarks = ?
                        WHERE app_id = ? AND status = 'SELECTED'
                        """)) {
                    ps.setString(1, cleanReason);
                    ps.setInt(2, adminId);
                    ps.setString(3, cleanReason);
                    ps.setLong(4, applicationId);
                    appUpdated = ps.executeUpdate();
                }
                if (appUpdated != 1) {
                    throw new BusinessRuleException("Application #" + applicationId + " could not be rejected.");
                }

                PermitDao.setStatus(c, permit.permitId(), "CANCELLED");

                AuditDao.log(c, "APPLICATION", applicationId, "SELECTED", "REJECTED", adminId, cleanReason);
                AuditDao.log(c, "PERMIT", permit.permitId(), "RESERVED", "CANCELLED", adminId,
                        "Reserved permit cancelled on application rejection: " + cleanReason);

                Optional<Long> promotedAppId = WaitlistService.promoteForSlot(
                        c, app.windowId(), permit.slotId(), permit.shift(), adminId);

                c.commit();
                return new RejectionResult(applicationId, permit.permitId(), promotedAppId);
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    /**
     * Moves a {@code SELECTED} application's {@code RESERVED} permit to a different eligible
     * slot/shift in one atomic JDBC transaction, keeping status {@code SELECTED} for review.
     */
    @PreAuthorize("hasRole('ADMIN')")
    public OverrideResult overrideAllocation(long applicationId, int newSlotId, Shift newShift,
                                             int adminId, String reason) throws SQLException {
        if (newShift == null) {
            throw new BusinessRuleException("Target shift is required.");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("A reason is required for manual allocation override.");
        }
        String cleanReason = reason.trim();

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                LockedApp app = lockApplication(c, applicationId);
                if (!"SELECTED".equals(app.status())) {
                    throw new BusinessRuleException("Only SELECTED applications can be overridden. Current status: " + app.status());
                }

                LockedPermit oldPermit = lockPermitForApplication(c, applicationId);
                if (!"RESERVED".equals(oldPermit.status())) {
                    throw new BusinessRuleException("Only RESERVED permits can be overridden. Current status: " + oldPermit.status());
                }

                if (oldPermit.slotId() == newSlotId && oldPermit.shift() == newShift) {
                    throw new BusinessRuleException("Target slot and shift are identical to current allocation.");
                }

                // Validate target slot, vending_allowed, and vendor category compatibility using P1 DAOs
                int targetZoneId;
                try {
                    targetZoneId = SlotDao.zoneIdOf(c, newSlotId);
                } catch (IllegalArgumentException ex) {
                    throw new BusinessRuleException(ex.getMessage());
                }
                if (!isZoneVendingAllowed(c, targetZoneId)) {
                    throw new BusinessRuleException("Target zone #" + targetZoneId + " does not allow vending.");
                }
                Vendor vendor = VendorDao.findById(c, app.vendorId());
                if (vendor == null || !ZoneCategoryDao.isCategoryAllowed(c, targetZoneId, vendor.category())) {
                    throw new BusinessRuleException("Vendor category is not allowed in target zone #" + targetZoneId);
                }

                int oldZoneId = SlotDao.zoneIdOf(c, oldPermit.slotId());

                // Release old reservation so uq_vendor_once allows the replacement hold
                PermitDao.setStatus(c, oldPermit.permitId(), "CANCELLED");

                HoldResult hold = PermitDao.holdSlot(
                        c, app.vendorId(), newSlotId, newShift,
                        oldPermit.startDate(), oldPermit.endDate(), applicationId);

                if (hold != HoldResult.HELD) {
                    throw new BusinessRuleException("Target slot #" + newSlotId + " (" + newShift + ") is unavailable: " + hold);
                }

                long newPermitId = PermitDao.findHolderPermitId(c, newSlotId, newShift)
                        .orElseThrow(() -> new IllegalStateException("Newly held permit not found."));

                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE application SET reviewed_at = NOW(), reviewed_by_user_id = ?, admin_remarks = ? WHERE app_id = ?")) {
                    ps.setInt(1, adminId);
                    ps.setString(2, cleanReason);
                    ps.setLong(3, applicationId);
                    ps.executeUpdate();
                }

                String oldDetail = "zone=" + oldZoneId + ",slot=" + oldPermit.slotId() + ",shift=" + oldPermit.shift();
                String newDetail = "zone=" + targetZoneId + ",slot=" + newSlotId + ",shift=" + newShift;
                insertAuditWithDetail(c, "ALLOCATION_OVERRIDE", applicationId,
                        "SELECTED", "SELECTED", oldDetail, newDetail, adminId, cleanReason);

                c.commit();
                return new OverrideResult(applicationId, oldPermit.permitId(), newPermitId, newSlotId, newShift);
            } catch (SQLException | RuntimeException | Error e) {
                rollbackQuietly(c, e);
                throw e;
            }
        }
    }

    // --- LOCKING & HELPERS ---

    private record LockedApp(long appId, int vendorId, int windowId, String status) {}

    private record LockedPermit(long permitId, int vendorId, int slotId, Shift shift,
                                LocalDate startDate, LocalDate endDate, String status) {}

    private LockedApp lockApplication(Connection c, long appId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT app_id, vendor_id, window_id, status FROM application WHERE app_id = ? FOR UPDATE")) {
            ps.setLong(1, appId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ResourceNotFoundException("Application not found: " + appId);
                }
                return new LockedApp(
                        rs.getLong("app_id"),
                        rs.getInt("vendor_id"),
                        rs.getInt("window_id"),
                        rs.getString("status")
                );
            }
        }
    }

    private LockedPermit lockPermitForApplication(Connection c, long appId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                """
                SELECT permit_id, vendor_id, slot_id, shift, start_date, end_date, status
                FROM permit
                WHERE app_id = ? AND status IN ('RESERVED', 'ACTIVE')
                ORDER BY permit_id DESC
                LIMIT 1
                FOR UPDATE
                """)) {
            ps.setLong(1, appId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new BusinessRuleException("No active or reserved permit found for application #" + appId);
                }
                Date sd = rs.getDate("start_date");
                Date ed = rs.getDate("end_date");
                return new LockedPermit(
                        rs.getLong("permit_id"),
                        rs.getInt("vendor_id"),
                        rs.getInt("slot_id"),
                        Shift.valueOf(rs.getString("shift")),
                        sd.toLocalDate(),
                        ed.toLocalDate(),
                        rs.getString("status")
                );
            }
        }
    }

    private boolean isZoneVendingAllowed(Connection c, int zoneId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT vending_allowed FROM zone WHERE zone_id = ?")) {
            ps.setInt(1, zoneId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    private void insertAuditWithDetail(Connection c, String entityType, long entityId,
                                       String oldStatus, String newStatus,
                                       String oldDetail, String newDetail,
                                       int actorId, String reason) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                """
                INSERT INTO audit_log (entity_type, entity_id, old_status, new_status, old_detail, new_detail, actor_id, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, entityType);
            ps.setLong(2, entityId);
            ps.setString(3, oldStatus);
            ps.setString(4, newStatus);
            ps.setString(5, oldDetail);
            ps.setString(6, newDetail);
            ps.setInt(7, actorId);
            ps.setString(8, reason);
            ps.executeUpdate();
        }
    }

    private static String generatePermitNumber(long permitId, LocalDate startDate) {
        int year = (startDate != null) ? startDate.getYear() : LocalDate.now().getYear();
        return String.format("SVP-%d-%06d", year, permitId);
    }

    private static void rollbackQuietly(Connection c, Throwable original) {
        try {
            c.rollback();
        } catch (SQLException rollbackError) {
            original.addSuppressed(rollbackError);
        }
    }
}
