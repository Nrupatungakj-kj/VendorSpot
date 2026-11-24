package com.svp.dao;

import com.svp.model.Shift;
import com.svp.model.WaitRow;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public final class WaitlistDao {
    private WaitlistDao() { }

    public static void add(Connection c, long appId, int windowId, int zoneId, Shift shift, int position) throws SQLException {
        String sql = "INSERT INTO waitlist(app_id, window_id, zone_id, shift, position) VALUES (?,?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, appId);
            ps.setInt(2, windowId);
            ps.setInt(3, zoneId);
            ps.setString(4, shift.name());
            ps.setInt(5, position);
            ps.executeUpdate();
        }
    }
/**
 * Finds the first waiting vendor for a specific allocation window,
 * zone and shift. Locks the selected row to prevent duplicate promotion.
 */
public static Optional<WaitRow> nextWaiting(
        Connection c,
        int windowId,
        int zoneId,
        Shift shift
) throws SQLException {

    String sql = """
        SELECT w.wait_id, w.app_id, a.vendor_id, w.window_id
        FROM waitlist w
        JOIN application a ON a.app_id = w.app_id
        WHERE w.window_id = ?
          AND w.zone_id = ?
          AND w.shift = ?
          AND w.status = 'WAITING'
        ORDER BY w.position, w.wait_id
        LIMIT 1
        FOR UPDATE
        """;

    try (PreparedStatement ps = c.prepareStatement(sql)) {
        ps.setInt(1, windowId);
        ps.setInt(2, zoneId);
        ps.setString(3, shift.name());

        try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return Optional.empty();
            }

            return Optional.of(new WaitRow(
                    rs.getLong("wait_id"),
                    rs.getLong("app_id"),
                    rs.getInt("vendor_id"),
                    rs.getInt("window_id")
            ));
        }
    }
}


    public static void setStatus(Connection c, long waitId, String status) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE waitlist SET status = ? WHERE wait_id = ?")) {
            ps.setString(1, status);
            ps.setLong(2, waitId);
            ps.executeUpdate();
        }
    }
}
