
package com.svp.service;

import java.sql.SQLException;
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

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TestDbGuard.class)
class PermitServiceIntegrationTest {

    private int createVendor(Connection c, String email)
            throws Exception {

        int vendorId;

        String sql = """
                INSERT INTO users
                    (full_name, email, password_hash, role)
                VALUES (?, ?, ?, 'VENDOR')
                """;

        try (PreparedStatement ps = c.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, "Temporary Permit Test Vendor");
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
            ps.setString(2, "Temporary Permit Test Business");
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

            ps.setString(1, "TEMP PERMIT TEST " + UUID.randomUUID());
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            ps.executeUpdate();

            try (ResultSet rs = ps.getGeneratedKeys()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    /**
     * Creates an application linked to the allocation window,
     * then creates a permit linked to that application.
     */
    private long createPermit(
            Connection c,
            int vendorId,
            int windowId,
            int slotId,
            Shift shift
    ) throws Exception {

        long appId = ApplicationDao.create(
                c,
                vendorId,
                windowId,
                List.of(new Choice(slotId, shift))
        );

        LocalDate start = LocalDate.now().plusDays(1);
        LocalDate end = start.plusMonths(3);

        assertEquals(
                HoldResult.HELD,
                PermitDao.holdSlot(
                        c, vendorId, slotId, shift,
                        start, end, appId)
        );

        return PermitDao.findHolderPermitId(c, slotId, shift)
                .orElseThrow();
    }

    /**
     * Creates a manually issued permit without an application.
     */
    private long createManualPermit(
            Connection c,
            int vendorId,
            int slotId,
            Shift shift
    ) throws Exception {

        LocalDate start = LocalDate.now().plusDays(1);
        LocalDate end = start.plusMonths(3);

        assertEquals(
                HoldResult.HELD,
                PermitDao.holdSlot(
                        c, vendorId, slotId, shift,
                        start, end, null)
        );

        return PermitDao.findHolderPermitId(c, slotId, shift)
                .orElseThrow();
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
                c, appId, "WAITLISTED",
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
                c, appId, windowId, zoneId, shift, position);

        return appId;
    }

    private int countAudit(
            Connection c, String entityType, long entityId)
            throws Exception {

        try (PreparedStatement ps = c.prepareStatement("""
                SELECT COUNT(*)
                FROM audit_log
                WHERE entity_type = ? AND entity_id = ?
                """)) {

            ps.setString(1, entityType);
            ps.setLong(2, entityId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    private String getPermitStatus(Connection c, long permitId)
            throws Exception {

        try (PreparedStatement ps = c.prepareStatement(
                "SELECT status FROM permit WHERE permit_id = ?")) {

            ps.setLong(1, permitId);

            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        }
    }

    private String getApplicationStatus(Connection c, long appId)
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

    private String getWaitlistStatus(Connection c, long appId)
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


private void cleanup(
        Connection c,
        int windowId,
        List<Integer> vendors,
        List<Long> permitIds
) throws Exception {

    // 1. Delete waitlist entries before their applications.
    if (windowId > 0) {
        try (PreparedStatement ps = c.prepareStatement("""
                DELETE FROM waitlist
                WHERE window_id = ?
                   OR app_id IN (
                       SELECT app_id
                       FROM application
                       WHERE window_id = ?
                   )
                """)) {

            ps.setInt(1, windowId);
            ps.setInt(2, windowId);
            ps.executeUpdate();
        }
    }

    // 2. Delete explicitly recorded test permits.
    for (long permitId : permitIds) {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM permit WHERE permit_id = ?")) {

            ps.setLong(1, permitId);
            ps.executeUpdate();
        }
    }

    // 3. Delete any other permits belonging to test vendors.
    for (int vendorId : vendors) {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM permit WHERE vendor_id = ?")) {

            ps.setInt(1, vendorId);
            ps.executeUpdate();
        }
    }

    // 4. Delete test applications.
    if (windowId > 0) {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM application WHERE window_id = ?")) {

            ps.setInt(1, windowId);
            ps.executeUpdate();
        }
    }

    // 5. Delete test vendors and their profiles.
    for (int vendorId : vendors) {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM users WHERE user_id = ?")) {

            ps.setInt(1, vendorId);
            ps.executeUpdate();
        }
    }

    // 6. Finally, delete the temporary allocation window.
    if (windowId > 0) {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM allocation_window WHERE window_id = ?")) {

            ps.setInt(1, windowId);
            ps.executeUpdate();
        }
    }
}

    @Test
    void shouldCancelPermitAndPromoteWaitingVendor()
            throws Exception {

        String id = UUID.randomUUID().toString();

        List<Integer> vendors = new ArrayList<>();
        List<Long> permits = new ArrayList<>();
        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                int oldVendor = createVendor(
                        c, "old-" + id + "@test.local");
                vendors.add(oldVendor);

                int waitingVendor = createVendor(
                        c, "waiting-" + id + "@test.local");
                vendors.add(waitingVendor);

                long oldPermit = createPermit(
                        c, oldVendor, windowId, 1, Shift.MORNING);
                permits.add(oldPermit);

                long waitingApp = createWaitingApplication(
                        c, waitingVendor, windowId, 1,
                        Shift.MORNING, 1);

                Optional<Long> promoted =
                        PermitService.releasePermit(
                                oldPermit, "CANCELLED", null);

                assertTrue(promoted.isPresent());
                assertEquals(waitingApp, promoted.get());

                assertEquals(
                        "CANCELLED", getPermitStatus(c, oldPermit));

                assertEquals(
                        "SELECTED",
                        getApplicationStatus(c, waitingApp));

                assertEquals(
                        "PROMOTED",
                        getWaitlistStatus(c, waitingApp));

                assertEquals(
                        1,
                        PermitDao.countHolders(
                                c, 1, Shift.MORNING));

                assertEquals(
                        1, countAudit(c, "PERMIT", oldPermit));

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors, permits);
                }
            }
        }
    }

    @Test
    void shouldRejectRepeatedPermitRelease()
            throws Exception {

        String id = UUID.randomUUID().toString();

        List<Integer> vendors = new ArrayList<>();
        List<Long> permits = new ArrayList<>();
        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                int vendor = createVendor(
                        c, "repeat-" + id + "@test.local");
                vendors.add(vendor);

                long permitId = createPermit(
                        c, vendor, windowId, 1, Shift.MORNING);
                permits.add(permitId);

                PermitService.releasePermit(
                        permitId, "CANCELLED", null);

                assertThrows(
                        IllegalStateException.class,
                        () -> PermitService.releasePermit(
                                permitId, "CANCELLED", null));

                assertEquals(
                        1, countAudit(c, "PERMIT", permitId));

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors, permits);
                }
            }
        }
    }

    @Test
    void shouldSupportExpiryAndRevocation()
            throws Exception {

        String id = UUID.randomUUID().toString();

        List<Integer> vendors = new ArrayList<>();
        List<Long> permits = new ArrayList<>();
        int windowId = 0;

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                windowId = createWindow(c);

                int vendorA = createVendor(
                        c, "expiry-" + id + "@test.local");
                vendors.add(vendorA);

                int vendorB = createVendor(
                        c, "revoke-" + id + "@test.local");
                vendors.add(vendorB);

                long permitA = createPermit(
                        c, vendorA, windowId, 1, Shift.MORNING);
                permits.add(permitA);

                long permitB = createPermit(
                        c, vendorB, windowId, 2, Shift.MORNING);
                permits.add(permitB);

                PermitService.releasePermit(
                        permitA, "EXPIRED", null);

                PermitService.releasePermit(
                        permitB, "REVOKED", null);

                assertEquals("EXPIRED",
                        getPermitStatus(c, permitA));

                assertEquals("REVOKED",
                        getPermitStatus(c, permitB));

                assertEquals(0,
                        PermitDao.countHolders(
                                c, 1, Shift.MORNING));

                assertEquals(0,
                        PermitDao.countHolders(
                                c, 2, Shift.MORNING));

                assertEquals(1,
                        countAudit(c, "PERMIT", permitA));

                assertEquals(1,
                        countAudit(c, "PERMIT", permitB));

            } finally {
                if (windowId > 0) {
                    cleanup(c, windowId, vendors, permits);
                }
            }
        }
    }

    @Test
    void shouldReleaseManualPermitWithoutWindow()
            throws Exception {

        String id = UUID.randomUUID().toString();

        List<Integer> vendors = new ArrayList<>();
        List<Long> permits = new ArrayList<>();

        try (Connection c = Db.get()) {
            try {
                c.setAutoCommit(true);

                int vendor = createVendor(
                        c, "manual-" + id + "@test.local");
                vendors.add(vendor);

                long permitId = createManualPermit(
                        c, vendor, 1, Shift.MORNING);
                permits.add(permitId);

                Optional<Long> promoted =
                        PermitService.releasePermit(
                                permitId, "CANCELLED", null);

                assertTrue(promoted.isEmpty());

                assertEquals(
                        "CANCELLED",
                        getPermitStatus(c, permitId));

                assertEquals(
                        0,
                        PermitDao.countHolders(
                                c, 1, Shift.MORNING));

                assertEquals(
                        1,
                        countAudit(c, "PERMIT", permitId));

            } finally {
                cleanup(c, 0, vendors, permits);
            }
        }
    }

@Test
void failedWaitlistPromotionMustRollbackPermitRelease()
        throws Exception {

    String id = UUID.randomUUID().toString();

    List<Integer> vendors = new ArrayList<>();
    List<Long> permits = new ArrayList<>();

    int windowId = 0;
    boolean triggerCreated = false;

    String triggerName = "trg_test_fail_waitlist_promotion";

    try {
        try (Connection c = Db.get()) {
            c.setAutoCommit(true);

            windowId = createWindow(c);

            int oldVendor = createVendor(
                    c, "rollback-old-" + id + "@test.local");
            vendors.add(oldVendor);

            int waitingVendor = createVendor(
                    c, "rollback-waiting-" + id + "@test.local");
            vendors.add(waitingVendor);

            long oldPermit = createPermit(
                    c, oldVendor, windowId, 1, Shift.MORNING);
            permits.add(oldPermit);

            long waitingApp = createWaitingApplication(
                    c, waitingVendor, windowId, 1,
                    Shift.MORNING, 1);

            // Force the waitlist promotion update to fail.
            try (Statement statement = c.createStatement()) {
                statement.execute(
                        "DROP TRIGGER IF EXISTS " + triggerName);

                statement.execute("""
                        CREATE TRIGGER trg_test_fail_waitlist_promotion
                        BEFORE UPDATE ON waitlist
                        FOR EACH ROW
                        BEGIN
                            IF NEW.status = 'PROMOTED' THEN
                                SIGNAL SQLSTATE '45000'
                                SET MESSAGE_TEXT =
                                    'Forced waitlist promotion failure';
                            END IF;
                        END
                        """);
            }

            triggerCreated = true;

            final long testPermitId = oldPermit;

            // The failure must propagate to the caller.
            assertThrows(
                    java.sql.SQLException.class,
                    () -> PermitService.releasePermit(
                            testPermitId, "CANCELLED", null)
            );

            // The permit release must have rolled back.
            assertEquals(
                    "RESERVED",
                    getPermitStatus(c, oldPermit));

            // The waitlist entry must remain unchanged.
            assertEquals(
                    "WAITING",
                    getWaitlistStatus(c, waitingApp));

            // The original permit must still occupy the slot.
            assertEquals(
                    1,
                    PermitDao.countHolders(
                            c, 1, Shift.MORNING));

            // No permit should have been created for the waiting vendor.
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM permit WHERE vendor_id = ?")) {

                ps.setInt(1, waitingVendor);

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, rs.getInt(1));
                }
            }

            // The permit audit entry must also have rolled back.
            assertEquals(
                    0,
                    countAudit(c, "PERMIT", oldPermit));

            System.out.println(
                    "Permit release rollback test passed.");
        }

    } finally {
        // Remove the temporary trigger before database cleanup.
        try (Connection c = Db.get();
             Statement statement = c.createStatement()) {

            statement.execute(
                    "DROP TRIGGER IF EXISTS " + triggerName);
        }

        if (windowId > 0) {
            try (Connection c = Db.get()) {
                c.setAutoCommit(true);
                cleanup(c, windowId, vendors, permits);
            }
        }
    }
}

}
