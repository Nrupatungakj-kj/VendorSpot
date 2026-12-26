package com.svp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

public final class DrawLogDao {
    private DrawLogDao() { }

    public static void save(Connection c, int windowId, long seed, String orderCsv, Integer adminId) throws SQLException {
        String sql = "INSERT INTO draw_log(window_id, seed, order_csv, run_by) VALUES (?,?,?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, windowId);
            ps.setLong(2, seed);
            ps.setString(3, orderCsv);
            if (adminId == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, adminId);
            ps.executeUpdate();
        }
    }
}
