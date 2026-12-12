package com.svp.demo;

import com.svp.dao.ApplicationDao;
import com.svp.dao.PermitDao;
import com.svp.model.Choice;
import com.svp.model.DrawResult;
import com.svp.model.Shift;
import com.svp.model.SlotView;
import com.svp.service.DrawService;
import com.svp.service.SlotService;
import com.svp.service.WaitlistService;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * TESTS T2-T4: draw replay, existing-vendors-first, waiting-list promotion.
 *
 * 30 vendors (10 are "existing") each rank 3 of the 10 Market Road MORNING slots.
 * There are only 10 slots, so about 20 vendors must be waitlisted.
 *
 * Run it with:  mvn -q compile exec:java -Dexec.mainClass=com.svp.demo.DrawDemo
 */
public class DrawDemo {

    static int failures = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "  PASS  " : "  FAIL  ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        final long SEED = 42L;
        final int VENDORS = 30, EXISTING = 10;
        int windowId;
        List<Integer> vendorIds;
        List<Integer> marketSlots = new ArrayList<>();
        Map<Integer, Boolean> existingByVendor = new HashMap<>();

        // ---------- set up fake data ----------
        try (Connection c = Db.get()) {
            TestData.deleteTestVendors(c);
            vendorIds = TestData.createVendors(c, VENDORS, EXISTING);
            for (int i = 0; i < vendorIds.size(); i++) existingByVendor.put(vendorIds.get(i), i < EXISTING);
            windowId = TestData.createWindow(c, "DEMO WINDOW", LocalDate.of(2026, 12, 15), LocalDate.of(2027, 6, 14));
            for (SlotView s : SlotService.listSlots(1, Shift.MORNING)) marketSlots.add(s.slotId());

            Random rnd = new Random(7);
            for (int vendorId : vendorIds) {
                List<Integer> pool = new ArrayList<>(marketSlots);
                Collections.shuffle(pool, rnd);
                List<Choice> choices = new ArrayList<>();
                for (int k = 0; k < 3; k++) choices.add(new Choice(pool.get(k), Shift.MORNING));
                ApplicationDao.create(c, vendorId, windowId, choices);
            }
        }

        // ---------- T2: run the draw ----------
        System.out.println("\n=== Draw run 1 (seed " + SEED + ") ===");
        DrawResult r1 = DrawService.runDraw(windowId, 1, SEED);
        System.out.println("  selected=" + r1.selected() + " waitlisted=" + r1.waitlisted() + " ineligible=" + r1.ineligible());
        Map<Integer, Integer> assignment1 = assignments(vendorIds);

        check(r1.selected() + r1.waitlisted() + r1.ineligible() == VENDORS, "every application got a decision");
        check(r1.selected() <= marketSlots.size(), "never more winners than slots (" + r1.selected() + " <= " + marketSlots.size() + ")");
        try (Connection c = Db.get()) {
            boolean noDuplicates = true;
            for (int slot : marketSlots) noDuplicates &= PermitDao.countHolders(c, slot, Shift.MORNING) <= 1;
            check(noDuplicates, "no slot has more than one holder");
        }

        // ---------- T3: existing vendors first ----------
        boolean groupOneFirst = true;
        boolean seenNewcomer = false;
        for (long appId : r1.drawOrder()) {
            int vendorId = vendorOfApp(appId);
            boolean existing = existingByVendor.get(vendorId);
            if (!existing) seenNewcomer = true;
            if (existing && seenNewcomer) groupOneFirst = false;
        }
        check(groupOneFirst, "all existing vendors come before all new applicants in the draw order");

        // ---------- T2: replay with the same seed ----------
        resetWindow(windowId, vendorIds);
        System.out.println("\n=== Draw run 2 (same seed " + SEED + ", after reset) ===");
        DrawResult r2 = DrawService.runDraw(windowId, 1, SEED);
        Map<Integer, Integer> assignment2 = assignments(vendorIds);
        check(r1.drawOrder().equals(r2.drawOrder()), "same seed gives the same draw order");
        check(assignment1.equals(assignment2), "same seed gives exactly the same slot for every vendor");

        // a different seed should normally give a different draw
        resetWindow(windowId, vendorIds);
        DrawResult r3 = DrawService.runDraw(windowId, 1, 43L);
        check(!r1.drawOrder().equals(r3.drawOrder()), "a different seed gives a different order");

        // ---------- T4: waiting-list promotion ----------
        // put the window back to the seed-42 outcome
        resetWindow(windowId, vendorIds);
        DrawService.runDraw(windowId, 1, SEED);
        int freedSlot = -1;
        long freedPermit = -1;
        try (Connection c = Db.get()) {
            for (int slot : marketSlots) {
                Optional<Long> p = PermitDao.findHolderPermitId(c, slot, Shift.MORNING);
                if (p.isPresent()) { freedSlot = slot; freedPermit = p.get(); break; }
            }
            PermitDao.setStatus(c, freedPermit, "CANCELLED");
            check(PermitDao.countHolders(c, freedSlot, Shift.MORNING) == 0, "cancelling a permit frees the slot");
        }
        System.out.println("\n=== Waiting-list promotion for freed slot " + freedSlot + " ===");
       Optional<Long> promoted = WaitlistService.promoteForSlot(
        windowId, freedSlot, Shift.MORNING, 1
);
        check(promoted.isPresent(), "someone was promoted from the waiting list");
        try (Connection c = Db.get()) {
            check(PermitDao.countHolders(c, freedSlot, Shift.MORNING) == 1, "the freed slot has exactly one holder again");
            if (promoted.isPresent()) {
                check("SELECTED".equals(ApplicationDao.getStatus(c, promoted.get())), "promoted application is marked SELECTED");
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT COUNT(*) FROM audit_log WHERE entity_type='APPLICATION' AND entity_id=? AND new_status='SELECTED' AND reason LIKE 'Promoted%'")) {
                    ps.setLong(1, promoted.get());
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); check(rs.getInt(1) >= 1, "the promotion is written to the audit log with a reason"); }
                }
            }
        }

        // ---------- clean up ----------
        try (Connection c = Db.get()) {
            TestData.deleteTestVendors(c);
            TestData.deleteWindow(c, windowId);
        }
        System.out.println(failures == 0 ? "\nRESULT: PASS" : "\nRESULT: FAIL (" + failures + " checks failed)");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** vendor id -> slot id they were given (or -1 for none). */
    static Map<Integer, Integer> assignments(List<Integer> vendorIds) throws Exception {
        Map<Integer, Integer> map = new HashMap<>();
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(
                "SELECT slot_id FROM permit WHERE vendor_id = ? AND holds_slot = 1")) {
            for (int v : vendorIds) {
                ps.setInt(1, v);
                try (ResultSet rs = ps.executeQuery()) { map.put(v, rs.next() ? rs.getInt(1) : -1); }
            }
        }
        return map;
    }

    static int vendorOfApp(long appId) throws Exception {
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement("SELECT vendor_id FROM application WHERE app_id = ?")) {
            ps.setLong(1, appId);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getInt(1); }
        }
    }

    /** Puts the demo window back to "applications submitted, no draw yet". */
    static void resetWindow(int windowId, List<Integer> vendorIds) throws Exception {
        try (Connection c = Db.get(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM permit WHERE vendor_id IN (SELECT user_id FROM users WHERE email LIKE '%@test.local')");
            st.executeUpdate("DELETE FROM waitlist WHERE window_id = " + windowId);
            st.executeUpdate("UPDATE application SET status='SUBMITTED', reason_code=NULL, reason_text=NULL WHERE window_id = " + windowId);
            st.executeUpdate("UPDATE allocation_window SET status='OPEN' WHERE window_id = " + windowId);
        }
    }
}
