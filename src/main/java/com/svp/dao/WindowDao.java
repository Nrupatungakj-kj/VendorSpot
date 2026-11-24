package com.svp.dao;

import com.svp.model.Window;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public final class WindowDao {
    private WindowDao() { }

    /** Returns the window, or null if it does not exist. */
    public static Window get(Connection c, int windowId) throws SQLException {
        String sql = "SELECT window_id, name, status, permit_start, permit_end FROM allocation_window WHERE window_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, windowId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new Window(rs.getInt(1), rs.getString(2), rs.getString(3),
                                  rs.getDate(4).toLocalDate(), rs.getDate(5).toLocalDate());
            }
        }
    }
/**
 * Retrieves and locks an allocation window until the
 * current transaction commits or rolls back.
 */
public static Window getForUpdate(
        Connection c, int windowId) throws SQLException {

    String sql = """
            SELECT window_id, name, status, permit_start, permit_end
            FROM allocation_window
            WHERE window_id = ?
            FOR UPDATE
            """;

    try (PreparedStatement ps = c.prepareStatement(sql)) {

        ps.setInt(1, windowId);

        try (ResultSet rs = ps.executeQuery()) {

            if (!rs.next()) {
                return null;
            }

            return new Window(
                    rs.getInt(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getDate(4).toLocalDate(),
                    rs.getDate(5).toLocalDate()
            );
        }
    }
}
    public static void setStatus(Connection c, int windowId, String status) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE allocation_window SET status = ? WHERE window_id = ?")) {
            ps.setString(1, status);
            ps.setInt(2, windowId);
            ps.executeUpdate();
        }
    }
}
