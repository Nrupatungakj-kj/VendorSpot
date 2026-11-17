package com.svp.dao;

import com.svp.model.Shift;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Optional;

public final class PermitDao {
    private PermitDao() { }

    /**
     * TODO (TASK 3) - THE MOST IMPORTANT METHOD IN THE PROJECT.
     *
     * Try to give a vendor a RESERVED permit for one slot + shift.
     *
     * Required behaviour:
     *  - INSERT one row into `permit` with status 'RESERVED' using a PreparedStatement.
     *  - Do NOT check first whether the slot is free. The database UNIQUE keys
     *    (uq_slot_once, uq_vendor_once) do the checking.
     *  - If the INSERT succeeds, return HoldResult.HELD.
     *  - If it fails with a duplicate-key error (use Db.isDuplicateKey(e)):
     *        message contains "uq_vendor_once" -> return HoldResult.VENDOR_ALREADY_HOLDS
     *        otherwise                         -> return HoldResult.SLOT_TAKEN
     *  - Any other SQLException must be re-thrown.
     *  - appId may be null (then store NULL in app_id).
     */
    
public static HoldResult holdSlot(Connection c, int vendorId, int slotId, Shift shift,
                                  LocalDate start, LocalDate end, Long appId) throws SQLException {

    String sql = """
        INSERT INTO permit
            (vendor_id, slot_id, shift, start_date, end_date, status, app_id)
        VALUES (?, ?, ?, ?, ?, 'RESERVED', ?)
        """;

    try (PreparedStatement ps = c.prepareStatement(sql)) {

        ps.setInt(1, vendorId);
        ps.setInt(2, slotId);
        ps.setString(3, shift.name());
        ps.setDate(4, Date.valueOf(start));
        ps.setDate(5, Date.valueOf(end));

        if (appId == null) {
            ps.setNull(6, Types.BIGINT);
        } else {
            ps.setLong(6, appId);
        }

        ps.executeUpdate();

        return HoldResult.HELD;

    } catch (SQLException e) {

        if (!Db.isDuplicateKey(e)) {
            throw e;
        }

        String message = e.getMessage();

        if (message != null && message.contains("uq_vendor_shift_once")) {
            return HoldResult.VENDOR_ALREADY_HOLDS;
        }

        return HoldResult.SLOT_TAKEN;
    }
}

/**
 * Checks whether a vendor already has a RESERVED or ACTIVE permit
 * that conflicts with the requested permit period and shift.
 */
public static boolean hasScheduleConflict(
        Connection c,
        int vendorId,
        Shift requestedShift,
        LocalDate start,
        LocalDate end
) throws SQLException {

    String sql = """
        SELECT 1
        FROM permit
        WHERE vendor_id = ?
          AND holds_slot = 1
          AND start_date <= ?
          AND end_date >= ?
          AND shift = ?
        LIMIT 1
        """;

    try (PreparedStatement ps = c.prepareStatement(sql)) {
        ps.setInt(1, vendorId);
        ps.setDate(2, Date.valueOf(end));
        ps.setDate(3, Date.valueOf(start));
        ps.setString(4, requestedShift.name());

        try (ResultSet rs = ps.executeQuery()) {
            return rs.next();
        }
    }
}
    /** Changes a permit's status (for example CANCELLED, EXPIRED, REVOKED frees the slot automatically). */
    public static void setStatus(Connection c, long permitId, String newStatus) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE permit SET status = ? WHERE permit_id = ?")) {
            ps.setString(1, newStatus);
            ps.setLong(2, permitId);
            ps.executeUpdate();
        }
    }

    /** How many RESERVED/ACTIVE permits exist for this slot + shift. The correct answer is always 0 or 1. */
    public static int countHolders(Connection c, int slotId, Shift shift) throws SQLException {
        String sql = "SELECT COUNT(*) FROM permit WHERE slot_id = ? AND shift = ? AND holds_slot = 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, slotId);
            ps.setString(2, shift.name());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    /** The permit id currently holding this slot + shift, if any. */
    public static Optional<Long> findHolderPermitId(Connection c, int slotId, Shift shift) throws SQLException {
        String sql = "SELECT permit_id FROM permit WHERE slot_id = ? AND shift = ? AND holds_slot = 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, slotId);
            ps.setString(2, shift.name());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getLong(1)) : Optional.empty();
            }
        }
    }
}
