
package com.svp.dao;

import com.svp.model.Vendor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public final class VendorDao {

    private VendorDao() { }

    /**
     * Returns vendor details, or null if the account is not a vendor
     * or does not have a vendor profile.
     */
    public static Vendor findById(Connection c, int vendorId)
            throws SQLException {

        String sql = """
                SELECT
                    u.user_id,
                    vp.category,
                    vp.verification,
                    u.role
                FROM users u
                JOIN vendor_profile vp
                    ON vp.vendor_id = u.user_id
                WHERE u.user_id = ?
                  AND u.role = 'VENDOR'
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setInt(1, vendorId);

            try (ResultSet rs = ps.executeQuery()) {

                if (!rs.next()) {
                    return null;
                }

                return new Vendor(
                        rs.getInt("user_id"),
                        rs.getString("category"),
                        rs.getString("verification"),
                        rs.getString("role")
                );
            }
        }
    }
}
