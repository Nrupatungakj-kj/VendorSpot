package com.svp.service;

import com.svp.dao.HoldResult;
import com.svp.dao.PermitDao;
import com.svp.model.ApplicationSubmissionResult;
import com.svp.model.Choice;
import com.svp.model.DrawResult;
import com.svp.model.EligibilityResult;
import com.svp.model.Shift;
import com.svp.util.Db;
import com.svp.util.TestDbGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Isolated local multi-vendor allocation, waitlist, determinism, and permit test
 * exercising the real P1 services strictly against {@code svp_ci_test}.
 * All fixtures use DEMO_VENDOR_01..08 and DEMO_LOCAL_* prefixes and are cleaned up after each test.
 */
@ExtendWith(TestDbGuard.class)
class LocalMultiVendorAllocationScenarioTest {

    private static final String PREFIX = "DEMO_LOCAL_";
    private static final long FIXED_SEED = 424242L;

    @AfterEach
    void cleanup() throws SQLException {
        try (Connection c = Db.get(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM draw_log WHERE window_id IN (SELECT window_id FROM allocation_window WHERE name LIKE '" + PREFIX + "%')");
            st.executeUpdate("DELETE FROM audit_log WHERE actor_id IN (SELECT user_id FROM users WHERE email LIKE 'demo_local_%@svp.local')");
            st.executeUpdate("DELETE FROM permit WHERE vendor_id IN (SELECT user_id FROM users WHERE email LIKE 'demo_local_%@svp.local')");
            st.executeUpdate("DELETE FROM waitlist WHERE window_id IN (SELECT window_id FROM allocation_window WHERE name LIKE '" + PREFIX + "%')");
            st.executeUpdate("DELETE FROM application WHERE window_id IN (SELECT window_id FROM allocation_window WHERE name LIKE '" + PREFIX + "%')");
            st.executeUpdate("DELETE FROM allocation_window WHERE name LIKE '" + PREFIX + "%'");
            st.executeUpdate("DELETE FROM zone_allowed_category WHERE zone_id IN (SELECT zone_id FROM zone WHERE code LIKE '" + PREFIX + "%')");
            st.executeUpdate("DELETE FROM slot WHERE zone_id IN (SELECT zone_id FROM zone WHERE code LIKE '" + PREFIX + "%')");
            st.executeUpdate("DELETE FROM zone WHERE code LIKE '" + PREFIX + "%'");
            st.executeUpdate("DELETE FROM vendor_profile WHERE vendor_id IN (SELECT user_id FROM users WHERE email LIKE 'demo_local_%@svp.local')");
            st.executeUpdate("DELETE FROM users WHERE email LIKE 'demo_local_%@svp.local'");
        }
    }

    @Test
    void fullMultiVendorAllocationWaitlistAndDeterminismScenarios() throws SQLException {
        Fixture f = createFixture("RUN1");

        // Duplicate application prevention (Scenario H1)
        ApplicationSubmissionResult dup = ApplicationService.submit(
                f.vendorIds.get("DEMO_VENDOR_01"),
                f.windowId,
                f.zone1Id,
                List.of(new Choice(f.z1Slot1, Shift.MORNING)),
                "Duplicate attempt", null, null, null
        );
        assertFalse(dup.submitted(), "Duplicate application in same window must be rejected");
        assertEquals("DUPLICATE_APPLICATION", dup.eligibility().reasonCode());

        // Execute real P1 draw with fixed seed
        DrawResult r1 = DrawService.runDraw(f.windowId, f.adminId, FIXED_SEED);

        // Print full per-application report
        System.out.println("=== P1 DRAW REPORT (RUN1, seed=" + r1.seed() + ") ===");
        System.out.println("Summary: selected=" + r1.selected() + ", waitlisted=" + r1.waitlisted() + ", ineligible=" + r1.ineligible());
        List<AppOutcome> outcomes1 = fetchOutcomes(f.windowId);
        for (AppOutcome o : outcomes1) {
            System.out.printf("App#%d | Vendor#%d (%s) | Cat=%s | Status=%s | ReasonCode=%s | WaitPos=%s | Permit=%s (slot=%s, shift=%s)%n",
                    o.appId, o.vendorId, o.vendorName, o.category, o.status, o.reasonCode,
                    o.waitlistPos == null ? "-" : o.waitlistPos,
                    o.permitStatus == null ? "-" : o.permitStatus,
                    o.permitSlotId == null ? "-" : o.permitSlotId,
                    o.permitShift == null ? "-" : o.permitShift);
        }

        // Assertions for Scenarios A-F
        assertEquals(8, outcomes1.size(), "All 8 demo applications must exist");
        assertEquals(1, r1.ineligible(), "DEMO_VENDOR_07 (Clothing in Flowers/Food zone) must be INELIGIBLE");
        assertTrue(r1.waitlisted() >= 1, "At least 1 competing vendor must be WAITLISTED");
        assertEquals(8, r1.selected() + r1.waitlisted() + r1.ineligible(), "Every application must resolve to SELECTED, WAITLISTED, or INELIGIBLE");

        // Verify DEMO_VENDOR_07 (Scenario E) is INELIGIBLE
        AppOutcome v7 = findByVendor(outcomes1, "DEMO_VENDOR_07");
        assertEquals("INELIGIBLE", v7.status);
        assertEquals("NO_VALID_CATEGORY_PREFERENCE", v7.reasonCode);

        // Verify DEMO_VENDOR_06 (Scenario C - EVENING on z1Slot1) is SELECTED with EVENING shift
        AppOutcome v6 = findByVendor(outcomes1, "DEMO_VENDOR_06");
        assertEquals("SELECTED", v6.status);
        assertEquals(f.z1Slot1, v6.permitSlotId);
        assertEquals("EVENING", v6.permitShift);

        // Verify DEMO_VENDOR_01 (Scenario A - MORNING on z1Slot1) is SELECTED with MORNING shift (no conflict with v6!)
        AppOutcome v1 = findByVendor(outcomes1, "DEMO_VENDOR_01");
        assertEquals("SELECTED", v1.status);
        assertEquals(f.z1Slot1, v1.permitSlotId);
        assertEquals("MORNING", v1.permitShift);

        // Verify DEMO_VENDOR_02 (Scenario A - MORNING on z2Slot1) is SELECTED
        AppOutcome v2 = findByVendor(outcomes1, "DEMO_VENDOR_02");
        assertEquals("SELECTED", v2.status);
        assertEquals(f.z2Slot1, v2.permitSlotId);
        assertEquals("MORNING", v2.permitShift);

        // Verify NO slot+shift is allocated twice (Scenario H2)
        verifyNoDoubleAllocation(f.windowId);

        // Verify duplicate hold on an already reserved slot returns SLOT_TAKEN (Scenario H2)
        try (Connection c = Db.get()) {
            HoldResult conflict = PermitDao.holdSlot(
                    c, f.vendorIds.get("DEMO_VENDOR_07"), f.z1Slot1, Shift.MORNING,
                    LocalDate.now().plusDays(1), LocalDate.now().plusDays(90), v7.appId);
            assertEquals(HoldResult.SLOT_TAKEN, conflict, "Second vendor on same slot/shift must get SLOT_TAKEN");

            // Verify duplicate hold by vendor already holding a permit returns VENDOR_ALREADY_HOLDS
            HoldResult dupVendor = PermitDao.holdSlot(
                    c, f.vendorIds.get("DEMO_VENDOR_01"), f.z2Slot1, Shift.EVENING,
                    LocalDate.now().plusDays(1), LocalDate.now().plusDays(90), v1.appId);
            assertEquals(HoldResult.VENDOR_ALREADY_HOLDS, dupVendor, "Vendor already holding permit must get VENDOR_ALREADY_HOLDS");
        }

        // Verify Scenario G: cancel a selected permit on z1Slot2 MORNING and promote from waitlist
        AppOutcome slot2MorningHolder = outcomes1.stream()
                .filter(o -> "SELECTED".equals(o.status) && Integer.valueOf(f.z1Slot2).equals(o.permitSlotId) && "MORNING".equals(o.permitShift))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected a SELECTED holder for z1Slot2 MORNING"));

        Optional<Long> promoted;
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            PermitDao.setStatus(c, slot2MorningHolder.permitId, "CANCELLED");
            promoted = WaitlistService.promoteForSlot(c, f.windowId, f.z1Slot2, Shift.MORNING, f.adminId);
            c.commit();
        }
        assertTrue(promoted.isPresent(), "Waitlisted vendor must be promoted when z1Slot2 MORNING is released");
        System.out.println("Waitlist promotion result: promotedAppId=" + promoted.get() + " (replacing releasedAppId=" + slot2MorningHolder.appId + ")");

        // Verify determinism: identical second window with same seed produces identical outcome counts & vendor draw order
        Fixture f2 = createFixture("RUN2");
        DrawResult r2 = DrawService.runDraw(f2.windowId, f2.adminId, FIXED_SEED);
        assertEquals(r1.selected(), r2.selected(), "Same seed must produce same selected count");
        assertEquals(r1.waitlisted(), r2.waitlisted(), "Same seed must produce same waitlisted count");
        assertEquals(r1.ineligible(), r2.ineligible(), "Same seed must produce same ineligible count");

        List<String> order1 = mapAppIdsToVendorNames(f.windowId, r1.drawOrder());
        List<String> order2 = mapAppIdsToVendorNames(f2.windowId, r2.drawOrder());
        assertEquals(order1, order2, "Same seed must produce identical ranked vendor draw order");
        System.out.println("Determinism check PASSED: order=" + order1);

        // Verify repeated draw on DRAWN window is rejected
        assertThrows(IllegalStateException.class,
                () -> DrawService.runDraw(f.windowId, f.adminId, FIXED_SEED),
                "Repeated draw on already DRAWN window must fail");
    }

    private Fixture createFixture(String tag) throws SQLException {
        int adminId = createUser("demo_local_adm_" + tag + "@svp.local", "DEMO ADMIN " + tag, "ADMIN", "966600" + (tag.equals("RUN1") ? "01" : "51"));
        int z1 = createZone(PREFIX + tag + "_Z1", "Demo Market Alpha " + tag, true);
        int z2 = createZone(PREFIX + tag + "_Z2", "Demo Market Beta " + tag, true);
        createZone(PREFIX + tag + "_ZR", "Demo Restricted Zone " + tag, false);

        allowCategory(z1, "Fruits & vegetables");
        allowCategory(z1, "Food & beverages");
        allowCategory(z2, "Flowers");
        allowCategory(z2, "Food & beverages");

        int z1Slot1 = createSlot(z1, "A-01");
        int z1Slot2 = createSlot(z1, "A-02");
        int z2Slot1 = createSlot(z2, "B-01");

        int windowId = createOpenWindow(PREFIX + tag + "_WIN");

        Map<String, Integer> vendorIds = new LinkedHashMap<>();
        String[][] specs = {
                {"DEMO_VENDOR_01", "Fruits & vegetables", "11"},
                {"DEMO_VENDOR_02", "Flowers",             "12"},
                {"DEMO_VENDOR_03", "Fruits & vegetables", "13"},
                {"DEMO_VENDOR_04", "Food & beverages",    "14"},
                {"DEMO_VENDOR_05", "Fruits & vegetables", "15"},
                {"DEMO_VENDOR_06", "Food & beverages",    "16"},
                {"DEMO_VENDOR_07", "Clothing",            "17"},
                {"DEMO_VENDOR_08", "Fruits & vegetables", "18"}
        };
        String phonePrefix = tag.equals("RUN1") ? "966601" : "966602";
        for (String[] s : specs) {
            int vid = createVerifiedVendor("demo_local_" + tag + "_" + s[0] + "@svp.local", s[0], s[1], phonePrefix + s[2], tag);
            vendorIds.put(s[0], vid);
        }

        // A: distinct zones/slots
        submit(vendorIds.get("DEMO_VENDOR_01"), windowId, z1, List.of(new Choice(z1Slot1, Shift.MORNING)));
        submit(vendorIds.get("DEMO_VENDOR_02"), windowId, z2, List.of(new Choice(z2Slot1, Shift.MORNING)));
        // B: 4 vendors competing for z1Slot2 MORNING (DEMO_VENDOR_03, 04, 05, 08)
        submit(vendorIds.get("DEMO_VENDOR_03"), windowId, z1, List.of(new Choice(z1Slot2, Shift.MORNING)));
        // F: DEMO_VENDOR_04 has fallback 2nd preference (z1Slot2 EVENING)
        submit(vendorIds.get("DEMO_VENDOR_04"), windowId, z1, List.of(
                new Choice(z1Slot2, Shift.MORNING),
                new Choice(z1Slot2, Shift.EVENING)));
        submit(vendorIds.get("DEMO_VENDOR_05"), windowId, z1, List.of(new Choice(z1Slot2, Shift.MORNING)));
        // C: EVENING shift on z1Slot1 (non-conflicting with DEMO_VENDOR_01 MORNING)
        submit(vendorIds.get("DEMO_VENDOR_06"), windowId, z1, List.of(new Choice(z1Slot1, Shift.EVENING)));
        // E: ineligible category (Clothing in Flowers/Food-only zone)
        submit(vendorIds.get("DEMO_VENDOR_07"), windowId, z2, List.of(new Choice(z2Slot1, Shift.EVENING)));
        // Additional competing vendor for z1Slot2 MORNING (ensures multiple waitlist positions)
        submit(vendorIds.get("DEMO_VENDOR_08"), windowId, z1, List.of(new Choice(z1Slot2, Shift.MORNING)));

        return new Fixture(adminId, z1, z2, z1Slot1, z1Slot2, z2Slot1, windowId, vendorIds);
    }

    private void submit(int vendorId, int windowId, int zoneId, List<Choice> choices) throws SQLException {
        EligibilityResult er = null;
        try (Connection c = Db.get()) {
            er = EligibilityService.check(c, vendorId, windowId);
        }
        assertTrue(er.eligible(), "Vendor #" + vendorId + " should be eligible: " + er.reasonText());
        ApplicationSubmissionResult res = ApplicationService.submit(
                vendorId, windowId, zoneId, choices, "Demo test stall", null, null, null);
        assertTrue(res.submitted(), "Application should submit for vendor #" + vendorId);
    }

    private void verifyNoDoubleAllocation(int windowId) throws SQLException {
        String sql = """
                SELECT p.slot_id, p.shift, COUNT(*) AS cnt
                FROM permit p
                JOIN application a ON a.app_id = p.app_id
                WHERE a.window_id = ? AND p.status IN ('RESERVED', 'ACTIVE')
                GROUP BY p.slot_id, p.shift
                HAVING COUNT(*) > 1
                """;
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, windowId);
            try (ResultSet rs = ps.executeQuery()) {
                assertFalse(rs.next(), "No slot+shift may have more than one active/reserved permit");
            }
        }
    }

    private List<AppOutcome> fetchOutcomes(int windowId) throws SQLException {
        String sql = """
                SELECT a.app_id, a.vendor_id, u.full_name, vp.category, a.status, a.reason_code,
                       w.position AS wait_pos, p.permit_id, p.status AS permit_status, p.slot_id, p.shift
                FROM application a
                JOIN users u ON u.user_id = a.vendor_id
                JOIN vendor_profile vp ON vp.vendor_id = a.vendor_id
                LEFT JOIN waitlist w ON w.app_id = a.app_id
                LEFT JOIN permit p ON p.app_id = a.app_id AND p.status IN ('RESERVED', 'ACTIVE')
                WHERE a.window_id = ?
                ORDER BY a.app_id ASC
                """;
        List<AppOutcome> list = new ArrayList<>();
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, windowId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Integer wp = rs.getObject("wait_pos") != null ? rs.getInt("wait_pos") : null;
                    Long pid = rs.getObject("permit_id") != null ? rs.getLong("permit_id") : null;
                    Integer sid = rs.getObject("slot_id") != null ? rs.getInt("slot_id") : null;
                    list.add(new AppOutcome(
                            rs.getLong("app_id"), rs.getInt("vendor_id"), rs.getString("full_name"),
                            rs.getString("category"), rs.getString("status"), rs.getString("reason_code"),
                            wp, pid, rs.getString("permit_status"), sid, rs.getString("shift")));
                }
            }
        }
        return list;
    }

    private List<String> mapAppIdsToVendorNames(int windowId, List<Long> appIds) throws SQLException {
        Map<Long, String> map = new LinkedHashMap<>();
        for (AppOutcome o : fetchOutcomes(windowId)) {
            map.put(o.appId, o.vendorName);
        }
        return appIds.stream().map(map::get).toList();
    }

    private AppOutcome findByVendor(List<AppOutcome> outcomes, String name) {
        return outcomes.stream().filter(o -> name.equals(o.vendorName)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing outcome for " + name));
    }

    private int createUser(String email, String name, String role, String phone) throws SQLException {
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES (?, ?, ?, 'hash', ?, 1)",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setString(2, email);
            ps.setString(3, phone);
            ps.setString(4, role);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int createVerifiedVendor(String email, String name, String category, String phone, String tag) throws SQLException {
        int id = createUser(email, name, "VENDOR", phone);
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO vendor_profile (vendor_id, vendor_code, phone, category, verification, review_state) VALUES (?, ?, ?, ?, 'VERIFIED', 'STAFF_VERIFIED')")) {
            ps.setInt(1, id);
            ps.setString(2, "VND-DL-" + tag + "-" + name.substring(name.length() - 2));
            ps.setString(3, phone);
            ps.setString(4, category);
            ps.executeUpdate();
        }
        return id;
    }

    private int createZone(String code, String name, boolean vendingAllowed) throws SQLException {
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO zone (code, name, area_type, vending_allowed) VALUES (?, ?, 'MARKET', ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, code);
            ps.setString(2, name);
            ps.setBoolean(3, vendingAllowed);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private void allowCategory(int zoneId, String category) throws SQLException {
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO zone_allowed_category (zone_id, category) VALUES (?, ?)")) {
            ps.setInt(1, zoneId);
            ps.setString(2, category);
            ps.executeUpdate();
        }
    }

    private int createSlot(int zoneId, String slotNo) throws SQLException {
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO slot (zone_id, slot_no) VALUES (?, ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, zoneId);
            ps.setString(2, slotNo);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private int createOpenWindow(String name) throws SQLException {
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES (?, 'OPEN', ?, ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setDate(2, Date.valueOf(LocalDate.now().plusDays(1)));
            ps.setDate(3, Date.valueOf(LocalDate.now().plusDays(90)));
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private record Fixture(int adminId, int zone1Id, int zone2Id, int z1Slot1, int z1Slot2, int z2Slot1,
                           int windowId, Map<String, Integer> vendorIds) {}

    private record AppOutcome(long appId, int vendorId, String vendorName, String category, String status,
                              String reasonCode, Integer waitlistPos, Long permitId, String permitStatus,
                              Integer permitSlotId, String permitShift) {}
}
