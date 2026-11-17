
package com.svp.service;

import com.svp.dao.ApplicationDao;
import com.svp.dao.HoldResult;
import com.svp.dao.PermitDao;
import com.svp.model.Choice;
import com.svp.model.DrawResult;
import com.svp.model.Shift;
import com.svp.service.DrawService;
import com.svp.util.Db;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DrawServiceIntegrationTest {

    private int createTestVendor(
        Connection c,
        String email,
        boolean existingVendor,
        String category
) throws Exception {

        String userSql = """
            INSERT INTO users
                (full_name, email, password_hash, role)
            VALUES (?, ?, ?, 'VENDOR')
            """;

        int vendorId;

        try (PreparedStatement ps = c.prepareStatement(
                userSql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, "Temporary Draw Test Vendor");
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
    VALUES (?, ?, ?, ?, 'VERIFIED')
    """;
        try (PreparedStatement ps = c.prepareStatement(profileSql)) {
           ps.setInt(1, vendorId);
           ps.setString(2, "Temporary Draw Test Business");
           ps.setString(3, category);
           ps.setInt(4, existingVendor ? 1 : 0);
           ps.executeUpdate();
        }

        return vendorId;
    }

    private int createTestWindow(Connection c) throws Exception {

        String sql = """
            INSERT INTO allocation_window
                (name, permit_start, permit_end)
            VALUES (?, ?, ?)
            """;

        LocalDate start = LocalDate.now().plusDays(1);
        LocalDate end = start.plusMonths(3);

        try (PreparedStatement ps = c.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, "TEMP DRAW TEST " + UUID.randomUUID());
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));

            ps.executeUpdate();

            try (ResultSet rs = ps.getGeneratedKeys()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    private String[] getApplicationStatus(
            Connection c, long appId) throws Exception {

        String sql = """
            SELECT status, reason_code
            FROM application
            WHERE app_id = ?
            """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, appId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());

                return new String[] {
                    rs.getString("status"),
                    rs.getString("reason_code")
                };
            }
        }
    }

    private void cleanup(
            Connection c, int windowId, List<Integer> vendorIds)
            throws Exception {

        // Delete permits created for the temporary vendors first.
        for (int vendorId : vendorIds) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM permit WHERE vendor_id = ?")) {
                ps.setInt(1, vendorId);
                ps.executeUpdate();
            }
        }

        // Remove audit records belonging to this test.
        try (PreparedStatement ps = c.prepareStatement("""
                DELETE FROM audit_log
                WHERE (entity_type = 'ALLOCATION_WINDOW' AND entity_id = ?)
                   OR (entity_type = 'APPLICATION'
                       AND entity_id IN (
                           SELECT app_id FROM application WHERE window_id = ?
                       ))
                """)) {
            ps.setInt(1, windowId);
            ps.setInt(2, windowId);
            ps.executeUpdate();
        }

        // Remove draw history.
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM draw_log WHERE window_id = ?")) {
            ps.setInt(1, windowId);
            ps.executeUpdate();
        }

        // Remove waitlist entries and applications for this test window.
        try (PreparedStatement ps = c.prepareStatement("""
                DELETE FROM waitlist
                WHERE window_id = ?
                """)) {
            ps.setInt(1, windowId);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM application WHERE window_id = ?")) {
            ps.setInt(1, windowId);
            ps.executeUpdate();
        }

        // Delete only the exact temporary users created by this test.
        for (int vendorId : vendorIds) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM users WHERE user_id = ?")) {
                ps.setInt(1, vendorId);
                ps.executeUpdate();
            }
        }

        // Finally remove the temporary window.
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM allocation_window WHERE window_id = ?")) {
            ps.setInt(1, windowId);
            ps.executeUpdate();
        }
    }

    @Test
    void drawHandlesPriorityPreferencesWaitlistAndIneligibleVendors()
            throws Exception {

        String uniqueId = UUID.randomUUID().toString();

        List<Integer> vendorIds = new ArrayList<>();
        int windowId = 0;

        long existingApp = 0;
        long newAppB = 0;
        long newAppC = 0;
        long alreadyHoldsApp = 0;

        try (Connection c = Db.get()) {

            c.setAutoCommit(true);

            try {
                // 1. Create a separate temporary allocation window.
                windowId = createTestWindow(c);

                // 2. Create four temporary verified vendors.
                int vendorA = createTestVendor(
                        c, "draw-a-" + uniqueId + "@integration.local", true, "Fruits & vegetables"
);
                vendorIds.add(vendorA);

                int vendorB = createTestVendor(
                        c, "draw-b-" + uniqueId + "@integration.local", false, "Fruits & vegetables");
                vendorIds.add(vendorB);

                int vendorC = createTestVendor(
                        c, "draw-c-" + uniqueId + "@integration.local", false, "Fruits & vegetables");
                vendorIds.add(vendorC);

                int vendorD = createTestVendor(
                        c, "draw-d-" + uniqueId + "@integration.local", false,"Flowers");
                vendorIds.add(vendorD);

                // 3. Create applications with ranked choices.
                existingApp = ApplicationDao.create(
                        c, vendorA, windowId,
                        List.of(new Choice(1, Shift.MORNING)));

                newAppB = ApplicationDao.create(
                        c, vendorB, windowId,
                        List.of(
                            new Choice(1, Shift.MORNING),
                            new Choice(2, Shift.MORNING)
                        ));

                newAppC = ApplicationDao.create(
                        c, vendorC, windowId,
                        List.of(
                            new Choice(1, Shift.MORNING),
                            new Choice(2, Shift.MORNING)
                        ));

               alreadyHoldsApp = ApplicationDao.create(
        c, vendorD, windowId,
        List.of(new Choice(19, Shift.EVENING)));

                // 4. Give vendor D a permit before the draw.
                LocalDate start = LocalDate.now().plusDays(1);
                LocalDate end = start.plusMonths(3);

                HoldResult hold = PermitDao.holdSlot(
                        c, vendorD, 3, Shift.EVENING,
                        start, end, null);

                assertEquals(HoldResult.HELD, hold);

            } catch (Exception e) {
                // Clean up even if test setup fails.
                if (windowId > 0) {
                    cleanup(c, windowId, vendorIds);
                }
                throw e;
            }
        }

        try {
            // 5. Run the draw using a fixed seed.
            long testSeed = 424242L;

            DrawResult result = DrawService.runDraw(
                    windowId, null, testSeed);

            // 6. Verify the summary counts.
            assertEquals(2, result.selected());
            assertEquals(1, result.waitlisted());
            assertEquals(1, result.ineligible());
            assertEquals(testSeed, result.seed());

           // 7. Verify all four category-compatible applications
// participated in the ranked draw.
assertEquals(4, result.drawOrder().size());
assertTrue(result.drawOrder().contains(existingApp));
assertTrue(result.drawOrder().contains(newAppB));
assertTrue(result.drawOrder().contains(newAppC));
assertTrue(result.drawOrder().contains(alreadyHoldsApp));

            // 8. The first of B/C in draw order gets slot 2.
         final long appB = newAppB;
final long appC = newAppC;

long winnerAmongNew = result.drawOrder().stream()
        .filter(id -> id == appB || id == appC)
        .findFirst()
        .orElseThrow();

            long waitingAmongNew =
                    winnerAmongNew == newAppB ? newAppC : newAppB;

            try (Connection c = Db.get()) {

                String[] existingStatus =
                        getApplicationStatus(c, existingApp);

                assertEquals("SELECTED", existingStatus[0]);
                assertTrue(existingStatus[1].startsWith("DRAWN_POSITION_"));

                String[] winnerStatus =
                        getApplicationStatus(c, winnerAmongNew);

                assertEquals("SELECTED", winnerStatus[0]);

                int winnerPosition =
                        result.drawOrder().indexOf(winnerAmongNew) + 1;

                assertEquals(
                        "DRAWN_POSITION_" + winnerPosition + "_CHOICE_2",
                        winnerStatus[1]);

                String[] waitingStatus =
                        getApplicationStatus(c, waitingAmongNew);

                assertEquals("WAITLISTED", waitingStatus[0]);
                assertEquals("ALL_CHOICES_TAKEN", waitingStatus[1]);

                String[] ineligibleStatus =
                        getApplicationStatus(c, alreadyHoldsApp);

                assertEquals("INELIGIBLE", ineligibleStatus[0]);
                assertEquals("ALREADY_HOLDS_PERMIT", ineligibleStatus[1]);

                // 9. Verify the window was marked DRAWN.
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT status FROM allocation_window WHERE window_id = ?")) {

                    ps.setInt(1, windowId);

                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals("DRAWN", rs.getString(1));
                    }
                }

                // 10. Verify the saved draw seed and order.
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT seed, order_csv
                        FROM draw_log
                        WHERE window_id = ?
                        """)) {

                    ps.setInt(1, windowId);

                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals(testSeed, rs.getLong("seed"));

                        String expectedOrder = result.drawOrder().stream()
                                .map(String::valueOf)
                                .collect(java.util.stream.Collectors.joining(","));

                        assertEquals(expectedOrder, rs.getString("order_csv"));
                    }
                }

                // 11. Verify the audit records were saved.
                try (PreparedStatement ps = c.prepareStatement("""
                        SELECT COUNT(*)
                        FROM audit_log
                        WHERE (entity_type = 'APPLICATION'
                               AND entity_id IN (
                                   SELECT app_id FROM application
                                   WHERE window_id = ?
                               ))
                           OR (entity_type = 'ALLOCATION_WINDOW'
                               AND entity_id = ?)
                        """)) {

                    ps.setInt(1, windowId);
                    ps.setInt(2, windowId);

                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals(5, rs.getInt(1));
                    }
                }
            }

            System.out.println(
                    "DrawService integration test passed successfully.");

        } finally {
            // 12. Remove only records created by this test.
            try (Connection c = Db.get()) {
                c.setAutoCommit(true);
                cleanup(c, windowId, vendorIds);
            }
        }
    }
}
