
package com.svp.dao;

import com.svp.model.Vendor;
import com.svp.util.Db;
import com.svp.util.TestDbGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TestDbGuard.class)
class VendorDaoIntegrationTest {

    private int createTestVendor(
            Connection c, String email, String verification)
            throws Exception {

        String userSql = """
                INSERT INTO users
                    (full_name, email, password_hash, role)
                VALUES (?, ?, ?, 'VENDOR')
                """;

        int vendorId;

        try (PreparedStatement ps = c.prepareStatement(
                userSql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, "Vendor DAO Test");
            ps.setString(2, email);
            ps.setString(3, "TEST_ONLY_NOT_A_REAL_HASH");

            ps.executeUpdate();

            try (ResultSet rs = ps.getGeneratedKeys()) {
                assertTrue(rs.next());
                vendorId = rs.getInt(1);
            }
        }

        String profileSql = """
                INSERT INTO vendor_profile
                    (vendor_id, category, verification)
                VALUES (?, ?, ?)
                """;

        try (PreparedStatement ps = c.prepareStatement(profileSql)) {
            ps.setInt(1, vendorId);
            ps.setString(2, "Fruits & vegetables");
            ps.setString(3, verification);
            ps.executeUpdate();
        }

        return vendorId;
    }

    private void deleteTestVendor(Connection c, int vendorId)
            throws Exception {

        if (vendorId <= 0) return;

        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM users WHERE user_id = ?")) {
            ps.setInt(1, vendorId);
            ps.executeUpdate();
        }
    }

    @Test
    void findByIdReturnsCorrectVendorDetails() throws Exception {

        String uniqueId = UUID.randomUUID().toString();
        int vendorId = 0;

        try (Connection c = Db.get()) {

            c.setAutoCommit(true);

            try {
                vendorId = createTestVendor(
                        c,
                        "vendor-dao-" + uniqueId + "@integration.local",
                        "VERIFIED"
                );

                Vendor vendor = VendorDao.findById(c, vendorId);

                assertNotNull(vendor);
                assertEquals(vendorId, vendor.vendorId());
                assertEquals("Fruits & vegetables", vendor.category());
                assertEquals("VERIFIED", vendor.verification());
                assertEquals("VENDOR", vendor.role());

                assertNull(VendorDao.findById(c, -1));

                System.out.println(
                        "VendorDao integration test passed.");

            } finally {
                deleteTestVendor(c, vendorId);
            }
        }
    }
}
