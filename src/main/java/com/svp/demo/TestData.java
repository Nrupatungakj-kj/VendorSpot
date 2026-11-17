package com.svp.demo;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Helpers that create and remove fake test data. All test vendors have emails ending in @test.local. */
public final class TestData {
    private TestData() { }

    public static void deleteTestVendors(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            // ON DELETE CASCADE also removes their profiles, applications, waiting-list rows and permits
            st.executeUpdate("DELETE FROM users WHERE email LIKE '%@test.local'");
        }
    }

    /** Creates n verified vendors. The first existingCount of them are "existing vendors" (draw group 1). */
    public static List<Integer> createVendors(Connection c, int n, int existingCount) throws SQLException {
        List<Integer> ids = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            int id;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO users(full_name, email, password_hash, role) VALUES (?,?,?, 'VENDOR')",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, "Test Vendor " + i);
                ps.setString(2, "vendor" + i + "@test.local");
                ps.setString(3, "NOT_A_REAL_HASH");
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) { keys.next(); id = keys.getInt(1); }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO vendor_profile(vendor_id, business_name, is_existing_vendor, verification) VALUES (?,?,?, 'VERIFIED')")) {
                ps.setInt(1, id);
                ps.setString(2, "Test Stall " + i);
                ps.setInt(3, i <= existingCount ? 1 : 0);
                ps.executeUpdate();
            }
            ids.add(id);
        }
        return ids;
    }

    public static int createWindow(Connection c, String name, LocalDate start, LocalDate end) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO allocation_window(name, status, permit_start, permit_end) VALUES (?, 'OPEN', ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) { keys.next(); return keys.getInt(1); }
        }
    }

    public static void deleteWindow(Connection c, int windowId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM draw_log WHERE window_id = ?")) {
            ps.setInt(1, windowId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM allocation_window WHERE window_id = ?")) {
            ps.setInt(1, windowId);
            ps.executeUpdate();
        }
    }
}
