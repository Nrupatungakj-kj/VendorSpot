package com.svp.service;

import com.svp.dao.ApplicationDao;
import com.svp.model.Choice;
import com.svp.model.EligibilityResult;
import com.svp.model.Shift;
import com.svp.util.Db;
import com.svp.util.TestDbGuard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TestDbGuard.class)
class EligibilityServiceIntegrationTest {

private int createVendor(
        Connection c, String verification, String category)
        throws Exception {

    String email = "eligibility-" + UUID.randomUUID()
            + "@integration.local";

    int vendorId;

    String userSql = """
            INSERT INTO users
                (full_name, email, password_hash, role)
            VALUES (?, ?, ?, 'VENDOR')
            """;

    try (PreparedStatement ps = c.prepareStatement(
            userSql, Statement.RETURN_GENERATED_KEYS)) {

        ps.setString(1, "Eligibility Test Vendor");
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
                (vendor_id, business_name, category,
                 is_existing_vendor, verification)
            VALUES (?, ?, ?, 0, ?)
            """;

    try (PreparedStatement ps = c.prepareStatement(profileSql)) {
        ps.setInt(1, vendorId);
        ps.setString(2, "Eligibility Test Business");
        ps.setString(3, category);
        ps.setString(4, verification);
        ps.executeUpdate();
    }

    return vendorId;
}

private int createWindow(Connection c) throws Exception {

    LocalDate start = LocalDate.now().plusDays(1);
    LocalDate end = start.plusMonths(3);

    String sql = """
            INSERT INTO allocation_window
                (name, permit_start, permit_end)
            VALUES (?, ?, ?)
            """;

    try (PreparedStatement ps = c.prepareStatement(
            sql, Statement.RETURN_GENERATED_KEYS)) {

        ps.setString(1, "ELIGIBILITY TEST " + UUID.randomUUID());
        ps.setDate(2, java.sql.Date.valueOf(start));
        ps.setDate(3, java.sql.Date.valueOf(end));

        ps.executeUpdate();

        try (ResultSet rs = ps.getGeneratedKeys()) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}

private void closeWindow(Connection c, int windowId)
        throws Exception {

    try (PreparedStatement ps = c.prepareStatement("""
            UPDATE allocation_window
            SET status = 'CLOSED'
            WHERE window_id = ?
            """)) {

        ps.setInt(1, windowId);
        assertEquals(1, ps.executeUpdate());
    }
}

@Test
void shouldRejectVendorThatDoesNotExist() throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            EligibilityResult result =
                    EligibilityService.check(c, Integer.MAX_VALUE, 1);

            assertFalse(result.eligible());
            assertEquals("VENDOR_NOT_FOUND", result.reasonCode());

        } finally {
            c.rollback();
        }
    }
}

@Test
void shouldRejectUnverifiedVendor() throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            int vendorId = createVendor(
                    c, "PENDING", "Fruits & vegetables");

            EligibilityResult result =
                    EligibilityService.check(c, vendorId, 1);

            assertFalse(result.eligible());
            assertEquals(
                    "VENDOR_NOT_VERIFIED",
                    result.reasonCode());

        } finally {
            c.rollback();
        }
    }
}

@Test
void shouldRejectVendorWithMissingCategory() throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            int vendorId = createVendor(c, "VERIFIED", "");

            EligibilityResult result =
                    EligibilityService.check(c, vendorId, 1);

            assertFalse(result.eligible());
            assertEquals(
                    "INVALID_VENDOR_CATEGORY",
                    result.reasonCode());

        } finally {
            c.rollback();
        }
    }
}

@Test
void shouldRejectNonexistentWindow() throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            int vendorId = createVendor(
                    c, "VERIFIED", "Fruits & vegetables");

            EligibilityResult result =
                    EligibilityService.check(
                            c, vendorId, Integer.MAX_VALUE);

            assertFalse(result.eligible());
            assertEquals("WINDOW_NOT_FOUND", result.reasonCode());

        } finally {
            c.rollback();
        }
    }
}

@Test
void shouldRejectClosedWindow() throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            int vendorId = createVendor(
                    c, "VERIFIED", "Fruits & vegetables");

            int windowId = createWindow(c);
            closeWindow(c, windowId);

            EligibilityResult result =
                    EligibilityService.check(c, vendorId, windowId);

            assertFalse(result.eligible());
            assertEquals("WINDOW_CLOSED", result.reasonCode());

        } finally {
            c.rollback();
        }
    }
}

@Test
void shouldRejectDuplicateApplication() throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            int vendorId = createVendor(
                    c, "VERIFIED", "Fruits & vegetables");

            int windowId = createWindow(c);

            // Create the vendor's first application.
            ApplicationDao.create(
                    c,
                    vendorId,
                    windowId,
                    List.of(new Choice(1, Shift.MORNING))
            );

            // The second application attempt must be rejected.
            EligibilityResult result =
                    EligibilityService.check(c, vendorId, windowId);

            assertFalse(result.eligible());
            assertEquals(
                    "DUPLICATE_APPLICATION",
                    result.reasonCode());

        } finally {
            c.rollback();
        }
    }
}
@Test
void shouldAcceptVerifiedVendorWithValidCategoryAndOpenWindow()
        throws Exception {

    try (Connection c = Db.get()) {
        c.setAutoCommit(false);

        try {
            int vendorId = createVendor(
                    c, "VERIFIED", "Fruits & vegetables");

            int windowId = createWindow(c);

            EligibilityResult result =
                    EligibilityService.check(c, vendorId, windowId);

            assertTrue(result.eligible());
            assertNull(result.reasonCode());
           assertEquals(
        "Vendor is eligible to apply.",
        result.reasonText());

        } finally {
            c.rollback();
        }
    }
}

}