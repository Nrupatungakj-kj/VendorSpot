
package com.svp.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class ZoneCategoryDao {

    private ZoneCategoryDao() {
    }

    /**
     * Checks whether a vendor category is permitted in a zone.
     */
    public static boolean isCategoryAllowed(
            Connection c, int zoneId, String category)
            throws SQLException {

        String sql = """
                SELECT 1
                FROM zone_allowed_category
                WHERE zone_id = ?
                  AND category = ?
                LIMIT 1
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, zoneId);
            ps.setString(2, category);

            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Retrieves all categories permitted in a zone.
     */
    public static List<String> findAllowedCategories(
            Connection c, int zoneId) throws SQLException {

        String sql = """
                SELECT category
                FROM zone_allowed_category
                WHERE zone_id = ?
                ORDER BY category
                """;

        List<String> categories = new ArrayList<>();

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, zoneId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    categories.add(rs.getString("category"));
                }
            }
        }

        return categories;
    }
}
