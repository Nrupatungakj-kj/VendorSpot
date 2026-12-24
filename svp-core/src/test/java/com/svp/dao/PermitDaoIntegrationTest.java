
package com.svp.dao;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TestDbGuard.class)
class PermitDaoIntegrationTest {

    private int createTestVendor(Connection c, String email)
            throws Exception {

        String userSql = """
            INSERT INTO users
                (full_name, email, password_hash, role)
            VALUES (?, ?, ?, 'VENDOR')
            """;

        int vendorId;

        try (PreparedStatement ps = c.prepareStatement(
                userSql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, "Temporary Test Vendor");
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
                (vendor_id, business_name, is_existing_vendor, verification)
            VALUES (?, ?, 0, 'VERIFIED')
            """;

        try (PreparedStatement ps = c.prepareStatement(profileSql)) {
            ps.setInt(1, vendorId);
            ps.setString(2, "Temporary Test Business");
            ps.executeUpdate();
        }

        return vendorId;
    }

    private void deleteTestVendor(Connection c, int vendorId)
            throws Exception {

        if (vendorId <= 0) {
            return;
        }

        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM users WHERE user_id = ?")) {
            ps.setInt(1, vendorId);
            ps.executeUpdate();
        }
    }

    @Test
    void holdSlotEnforcesSlotAndVendorUniqueness() throws Exception {

        String uniqueId = UUID.randomUUID().toString();

        int vendorA = 0;
        int vendorB = 0;

        try (Connection c = Db.get()) {

            c.setAutoCommit(true);

            try {
                vendorA = createTestVendor(
                    c, "test-a-" + uniqueId + "@integration.local");

                vendorB = createTestVendor(
                    c, "test-b-" + uniqueId + "@integration.local");

                LocalDate start = LocalDate.now().plusDays(1);
                LocalDate end = start.plusMonths(3);

                // Scenario 1: Vendor A reserves an available slot.
                HoldResult first = PermitDao.holdSlot(
                    c, vendorA, 1, Shift.MORNING,
                    start, end, null);

                assertEquals(HoldResult.HELD, first);

                // Scenario 2: Vendor B tries the same slot and shift.
                HoldResult second = PermitDao.holdSlot(
                    c, vendorB, 1, Shift.MORNING,
                    start, end, null);

                assertEquals(HoldResult.SLOT_TAKEN, second);

                // Scenario 3: Vendor A tries to reserve another slot.
                HoldResult third = PermitDao.holdSlot(
                    c, vendorA, 2, Shift.MORNING,
                    start, end, null);

                assertEquals(
                    HoldResult.VENDOR_ALREADY_HOLDS, third);

                // Verify that exactly one permit holds slot 1.
                assertEquals(
                    1, PermitDao.countHolders(c, 1, Shift.MORNING));

                // Slot 2 must remain available.
                assertEquals(
                    0, PermitDao.countHolders(c, 2, Shift.MORNING));

                System.out.println(
                    "All holdSlot integration checks passed.");

            } finally {
                // Delete only the two vendors created by this test.
                deleteTestVendor(c, vendorA);
                deleteTestVendor(c, vendorB);
            }
        }
    }
    @Test
void concurrentVendorsCannotReserveTheSameSlot() throws Exception {

    String uniqueId = UUID.randomUUID().toString();

    int vendorA = 0;
    int vendorB = 0;

    ExecutorService executor = Executors.newFixedThreadPool(2);

    try (Connection c = Db.get()) {

        c.setAutoCommit(true);

        try {
            vendorA = createTestVendor(
                c, "concurrent-a-" + uniqueId + "@integration.local");

            vendorB = createTestVendor(
                c, "concurrent-b-" + uniqueId + "@integration.local");

            LocalDate start = LocalDate.now().plusDays(1);
            LocalDate end = start.plusMonths(3);

            CyclicBarrier barrier = new CyclicBarrier(2);

            int finalVendorA = vendorA;
            int finalVendorB = vendorB;

            Future<HoldResult> resultA = executor.submit(() -> {
                try (Connection connection = Db.get()) {
                    barrier.await(10, TimeUnit.SECONDS);

                    return PermitDao.holdSlot(
                        connection,
                        finalVendorA,
                        1,
                        Shift.MORNING,
                        start,
                        end,
                        null
                    );
                }
            });

            Future<HoldResult> resultB = executor.submit(() -> {
                try (Connection connection = Db.get()) {
                    barrier.await(10, TimeUnit.SECONDS);

                    return PermitDao.holdSlot(
                        connection,
                        finalVendorB,
                        1,
                        Shift.MORNING,
                        start,
                        end,
                        null
                    );
                }
            });

            HoldResult outcomeA = resultA.get(15, TimeUnit.SECONDS);
            HoldResult outcomeB = resultB.get(15, TimeUnit.SECONDS);

            // Exactly one vendor must successfully reserve the slot.
            int successfulReservations = 0;

            if (outcomeA == HoldResult.HELD) {
                successfulReservations++;
            }

            if (outcomeB == HoldResult.HELD) {
                successfulReservations++;
            }

            assertEquals(1, successfulReservations);

            // The other vendor must find the slot already taken.
            assertTrue(
                (outcomeA == HoldResult.HELD
                    && outcomeB == HoldResult.SLOT_TAKEN)
                ||
                (outcomeB == HoldResult.HELD
                    && outcomeA == HoldResult.SLOT_TAKEN)
            );

            // Database must contain exactly one holder.
            assertEquals(
                1,
                PermitDao.countHolders(c, 1, Shift.MORNING)
            );

            System.out.println(
                "Concurrent reservation test passed. "
                + "Exactly one vendor obtained the slot."
            );

        } finally {
            deleteTestVendor(c, vendorA);
            deleteTestVendor(c, vendorB);
        }

    } finally {
        executor.shutdownNow();
    }
}
}
