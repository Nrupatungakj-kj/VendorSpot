
package com.svp.service;

import com.svp.dao.ApplicationDao;
import com.svp.dao.HoldResult;
import com.svp.dao.PermitDao;
import com.svp.dao.WaitlistDao;
import com.svp.model.Choice;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TestDbGuard.class)
class WaitlistServiceIntegrationTest {

    private int createVendor(Connection c, String email)
            throws Exception {

        int vendorId;

        String userSql = """
                INSERT INTO users
                    (full_name, email, password_hash, role)
                VALUES (?, ?, ?, 'VENDOR')
                """;

        try (PreparedStatement ps = c.prepareStatement(
                userSql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, "Temporary Waitlist Test Vendor");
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
                VALUES (?, ?, 'Fruits & vegetables', 0, 'VERIFIED')
                """;

        try (PreparedStatement ps = c.prepareStatement(profileSql)) {
            ps.setInt(1, vendorId);
            ps.setString(2, "Temporary Waitlist Business");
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

            ps.setString(1, "TEMP WAITLIST TEST " + UUID.randomUUID());
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            ps.executeUpdate();

            try (ResultSet rs = ps.getGeneratedKeys()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    private long createWaitingApplication(
            Connection c,
            int vendorId,
            int windowId,
            int slotId,
            Shift shift,
            int position
    ) throws Exception {

        long appId = ApplicationDao.create(
                c,
                vendorId,
                windowId,
                List.of(new Choice(slotId, shift))
        );

        ApplicationDao.setStatus(
                c,
                appId,
                "WAITLISTED",
                "ALL_CHOICES_TAKEN",
                "Waiting for a slot."
        );

        int zoneId;

        try (PreparedStatement ps = c.prepareStatement(
                "SELECT zone_id FROM slot WHERE slot_id = ?")) {

            ps.setInt(1, slotId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                zoneId = rs.getInt(1);
            }
        }

        WaitlistDao.add(
                c, appId, windowId, zoneId, shift, position
        );

        return appId;
    }

    private String applicationStatus(Connection c, long appId)
            throws Exception {

        try (PreparedStatement ps = c.prepareStatement(
                "SELECT status FROM application WHERE app_id = ?")) {

            ps.setLong(1, appId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        }
    }

    private String waitlistStatus(Connection c, long appId)
            throws Exception {

        try (PreparedStatement ps = c.prepareStatement(
                "SELECT status FROM waitlist WHERE app_id = ?")) {

            ps.setLong(1, appId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        }
    }

    private int countPermits(Connection c, int vendorId)
            throws Exception {

        try (PreparedStatement ps = c.prepareStatement(
                """
                SELECT COUNT(*)
                FROM permit
                WHERE vendor_id = ? AND holds_slot = 1
                """)) {

            ps.setInt(1, vendorId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    private void cleanup(
            Connection c,
            int windowId,
            List<Integer> vendorIds
    ) throws Exception {

        // Delete permits belonging to test vendors first.
        for (int vendorId : vendorIds) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM permit WHERE vendor_id = ?")) {

                ps.setInt(1, vendorId);
                ps.executeUpdate();
            }
        }

        // Delete application audit records.
        try (PreparedStatement ps = c.prepareStatement("""
                DELETE FROM audit_log
                WHERE entity_type = 'APPLICATION'
                  AND entity_id IN (
                      SELECT app_id
                      FROM application
                      WHERE window_id = ?
                  )
                """)) {

            ps.setInt(1, windowId);
            ps.executeUpdate();
        }

        // Delete waitlist records.
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM waitlist WHERE window_id = ?")) {

            ps.setInt(1, windowId);
            ps.executeUpdate();
        }

        // Delete applications.
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM application WHERE window_id = ?")) {

            ps.setInt(1, windowId);
            ps.executeUpdate();
        }

        // Delete test users.
        for (int vendorId : vendorIds) {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM users WHERE user_id = ?")) {

                ps.setInt(1, vendorId);
                ps.executeUpdate();
            }
        }

        // Delete the temporary allocation window.
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM allocation_window WHERE window_id = ?")) {

            ps.setInt(1, windowId);
            ps.executeUpdate();
        }
    }

    @Test
    void shouldPromoteFirstWaitingVendor() throws Exception {

        String id = UUID.randomUUID().toString();
        List<Integer> vendors = new ArrayList<>();
        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                int vendor = createVendor(
                        c, "promote-" + id + "@test.local");
                vendors.add(vendor);

                long appId = createWaitingApplication(
                        c, vendor, windowId, 1,
                        Shift.MORNING, 1);

                Optional<Long> promoted =
                        WaitlistService.promoteForSlot(
                                windowId, 1, Shift.MORNING, null);

                assertTrue(promoted.isPresent());
                assertEquals(appId, promoted.get());

                assertEquals("SELECTED",
                        applicationStatus(c, appId));
                assertEquals("PROMOTED",
                        waitlistStatus(c, appId));
                assertEquals(1, countPermits(c, vendor));

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors);
                }
            }
        }
    }

    @Test
    void shouldRemoveVendorAlreadyHoldingPermitAndPromoteNext()
            throws Exception {

        String id = UUID.randomUUID().toString();
        List<Integer> vendors = new ArrayList<>();
        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                int firstVendor = createVendor(
                        c, "already-holds-" + id + "@test.local");
                vendors.add(firstVendor);

                int secondVendor = createVendor(
                        c, "next-vendor-" + id + "@test.local");
                vendors.add(secondVendor);

                long firstApp = createWaitingApplication(
                        c, firstVendor, windowId, 1,
                        Shift.MORNING, 1);

                long secondApp = createWaitingApplication(
                        c, secondVendor, windowId, 1,
                        Shift.MORNING, 2);

                LocalDate start = LocalDate.now().plusDays(1);
                LocalDate end = start.plusMonths(3);

                assertEquals(HoldResult.HELD,
                        PermitDao.holdSlot(
                                c, firstVendor, 3, Shift.MORNING,
                                start, end, null));

                Optional<Long> promoted =
                        WaitlistService.promoteForSlot(
                                windowId, 1, Shift.MORNING, null);

                assertTrue(promoted.isPresent());
                assertEquals(secondApp, promoted.get());

                assertEquals("INELIGIBLE",
                        applicationStatus(c, firstApp));
                assertEquals("REMOVED",
                        waitlistStatus(c, firstApp));

                assertEquals("SELECTED",
                        applicationStatus(c, secondApp));
                assertEquals("PROMOTED",
                        waitlistStatus(c, secondApp));

                assertEquals(1, countPermits(c, firstVendor));
                assertEquals(1, countPermits(c, secondVendor));

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors);
                }
            }
        }
    }

    @Test
    void shouldNotPromoteWhenSlotIsAlreadyTaken() throws Exception {

        String id = UUID.randomUUID().toString();
        List<Integer> vendors = new ArrayList<>();
        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                int waitingVendor = createVendor(
                        c, "waiting-" + id + "@test.local");
                vendors.add(waitingVendor);

                int occupyingVendor = createVendor(
                        c, "occupying-" + id + "@test.local");
                vendors.add(occupyingVendor);

                long appId = createWaitingApplication(
                        c, waitingVendor, windowId, 1,
                        Shift.MORNING, 1);

                LocalDate start = LocalDate.now().plusDays(1);
                LocalDate end = start.plusMonths(3);

                assertEquals(HoldResult.HELD,
                        PermitDao.holdSlot(
                                c, occupyingVendor, 1, Shift.MORNING,
                                start, end, null));

                Optional<Long> promoted =
                        WaitlistService.promoteForSlot(
                                windowId, 1, Shift.MORNING, null);

                assertTrue(promoted.isEmpty());

                assertEquals("WAITLISTED",
                        applicationStatus(c, appId));
                assertEquals("WAITING",
                        waitlistStatus(c, appId));
                assertEquals(0, countPermits(c, waitingVendor));

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors);
                }
            }
        }
    }

    @Test
    void shouldReturnEmptyWhenNobodyIsWaiting() throws Exception {

        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                Optional<Long> promoted =
                        WaitlistService.promoteForSlot(
                                windowId, 1, Shift.MORNING, null);

                assertTrue(promoted.isEmpty());

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, List.of());
                }
            }
        }
    }

    @Test
    void shouldNotMixWaitlistsAcrossAllocationWindows()
            throws Exception {

        String id = UUID.randomUUID().toString();

        int windowA = 0;
        int windowB = 0;

        int vendorA = 0;
        int vendorB = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                // Create two independent allocation windows.
                windowA = createWindow(c);
                windowB = createWindow(c);

                vendorA = createVendor(
                        c, "window-a-" + id + "@test.local");

                vendorB = createVendor(
                        c, "window-b-" + id + "@test.local");

                long appA = createWaitingApplication(
                        c, vendorA, windowA, 1,
                        Shift.MORNING, 1);

                long appB = createWaitingApplication(
                        c, vendorB, windowB, 1,
                        Shift.MORNING, 1);

                // Promote only from Window B.
                Optional<Long> promoted =
                        WaitlistService.promoteForSlot(
                                windowB, 1, Shift.MORNING, null);

                assertTrue(promoted.isPresent());
                assertEquals(appB, promoted.get());

                // Window B applicant must be promoted.
                assertEquals("SELECTED",
                        applicationStatus(c, appB));

                assertEquals("PROMOTED",
                        waitlistStatus(c, appB));

                assertEquals(1, countPermits(c, vendorB));

                // Window A applicant must remain waiting.
                assertEquals("WAITLISTED",
                        applicationStatus(c, appA));

                assertEquals("WAITING",
                        waitlistStatus(c, appA));

                assertEquals(0, countPermits(c, vendorA));

            } finally {

                if (windowA > 0) {
                    cleanup(c, windowA,
                            vendorA > 0 ? List.of(vendorA) : List.of());
                }

                if (windowB > 0) {
                    cleanup(c, windowB,
                            vendorB > 0 ? List.of(vendorB) : List.of());
                }
            }
        }
    }

    @Test
    void concurrentPromotionRequestsCannotPromoteSameVendorTwice()
            throws Exception {

        String id = UUID.randomUUID().toString();

        List<Integer> vendors = new ArrayList<>();
        int windowId = 0;

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                // Capture a final value for use inside lambdas.
                final int promotionWindowId = windowId;

                int vendor = createVendor(
                        c, "concurrent-waitlist-" + id + "@test.local");

                vendors.add(vendor);

                long appId = createWaitingApplication(
                        c, vendor, windowId, 1,
                        Shift.MORNING, 1);

                // Ensure the slot is initially available.
                assertEquals(
                        0,
                        PermitDao.countHolders(
                                c, 1, Shift.MORNING)
                );

                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<Optional<Long>> resultA =
                        executor.submit(() -> {

                    barrier.await(10, TimeUnit.SECONDS);

                    return WaitlistService.promoteForSlot(
                            promotionWindowId,
                            1,
                            Shift.MORNING,
                            null
                    );
                });

                Future<Optional<Long>> resultB =
                        executor.submit(() -> {

                    barrier.await(10, TimeUnit.SECONDS);

                    return WaitlistService.promoteForSlot(
                            promotionWindowId,
                            1,
                            Shift.MORNING,
                            null
                    );
                });

                Optional<Long> outcomeA =
                        resultA.get(15, TimeUnit.SECONDS);

                Optional<Long> outcomeB =
                        resultB.get(15, TimeUnit.SECONDS);

                // Exactly one request should promote the waiting vendor.
                int successfulPromotions = 0;

                if (outcomeA.isPresent()) {
                    successfulPromotions++;
                    assertEquals(appId, outcomeA.get());
                }

                if (outcomeB.isPresent()) {
                    successfulPromotions++;
                    assertEquals(appId, outcomeB.get());
                }

                assertEquals(1, successfulPromotions);

                // Verify final database state.
                assertEquals(
                        "SELECTED",
                        applicationStatus(c, appId)
                );

                assertEquals(
                        "PROMOTED",
                        waitlistStatus(c, appId)
                );

                assertEquals(1, countPermits(c, vendor));

                assertEquals(
                        1,
                        PermitDao.countHolders(
                                c, 1, Shift.MORNING)
                );

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors);
                }
            }

        } finally {
            executor.shutdownNow();
        }
    }
}
