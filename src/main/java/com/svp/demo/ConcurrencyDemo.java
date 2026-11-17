package com.svp.demo;

import com.svp.dao.HoldResult;
import com.svp.dao.PermitDao;
import com.svp.model.Shift;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * TEST T1: 50 vendors try to take the SAME slot at the SAME moment, 20 rounds in a row.
 *   (a) NAIVE   = "check if free, then insert"   -> duplicates appear
 *   (b) SAFE    = PermitDao.holdSlot (database rule) -> exactly 1 winner every round
 *
 * Run it with:  mvn -q compile exec:java -Dexec.mainClass=com.svp.demo.ConcurrencyDemo
 */
public class ConcurrencyDemo {

    static final int THREADS = 50;
    static final int ROUNDS = 20;
    static final Shift SHIFT = Shift.MORNING;

    public static void main(String[] args) throws Exception {
        int slotId;
        List<Integer> vendors;
        try (Connection c = Db.get()) {
            TestData.deleteTestVendors(c);
            vendors = TestData.createVendors(c, THREADS, 0);
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT MIN(slot_id) FROM slot")) {
                rs.next();
                slotId = rs.getInt(1);
            }
        }

        // ---------- (a) NAIVE: check, then insert ----------
        int naiveBadRounds = 0, naiveWorst = 0;
        for (int round = 1; round <= ROUNDS; round++) {
            try (Connection c = Db.get(); Statement st = c.createStatement()) {
                st.executeUpdate("DELETE FROM permit_naive");
            }
            runRound(vendors, vendorId -> {
                try (Connection c = Db.get()) { return naiveClaim(c, vendorId, slotId); }
            });
            int holders = naiveHolders(slotId);
            if (holders > 1) naiveBadRounds++;
            naiveWorst = Math.max(naiveWorst, holders);
        }

        // ---------- (b) SAFE: database rule ----------
        int safeBadRounds = 0;
        LocalDate start = LocalDate.of(2026, 12, 15), end = LocalDate.of(2027, 6, 14);
        for (int round = 1; round <= ROUNDS; round++) {
            try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement("DELETE FROM permit WHERE slot_id = ? AND shift = ?")) {
                ps.setInt(1, slotId);
                ps.setString(2, SHIFT.name());
                ps.executeUpdate();
            }
            AtomicInteger wins = new AtomicInteger();
            runRound(vendors, vendorId -> {
                try (Connection c = Db.get()) {
                    boolean won = PermitDao.holdSlot(c, vendorId, slotId, SHIFT, start, end, null) == HoldResult.HELD;
                    if (won) wins.incrementAndGet();
                    return won;
                }
            });
            int holders;
            try (Connection c = Db.get()) { holders = PermitDao.countHolders(c, slotId, SHIFT); }
            if (holders != 1 || wins.get() != 1) safeBadRounds++;
        }

        try (Connection c = Db.get()) { TestData.deleteTestVendors(c); }

        System.out.println();
        System.out.println("=== T1: " + THREADS + " vendors, same slot, same moment, " + ROUNDS + " rounds ===");
        System.out.println("NAIVE (check, then insert): rounds with duplicate holders = " + naiveBadRounds + " / " + ROUNDS
                           + "   (worst round had " + naiveWorst + " holders for ONE slot)");
        System.out.println("SAFE  (database rule)     : rounds with a problem        = " + safeBadRounds + " / " + ROUNDS
                           + "   (every round must have exactly 1 winner)");
        boolean pass = safeBadRounds == 0;
        System.out.println(pass ? "RESULT: PASS" : "RESULT: FAIL");
        System.exit(pass ? 0 : 1);
    }

    /** The unsafe way: look first, then insert. Two threads can both see "free" before either inserts. */
    static boolean naiveClaim(Connection c, int vendorId, int slotId) throws Exception {
        try (PreparedStatement q = c.prepareStatement("SELECT COUNT(*) FROM permit_naive WHERE slot_id = ? AND shift = ?")) {
            q.setInt(1, slotId);
            q.setString(2, SHIFT.name());
            try (ResultSet rs = q.executeQuery()) {
                rs.next();
                if (rs.getInt(1) > 0) return false;
            }
        }
        Thread.sleep(3);   // a tiny delay, like a real network or server delay, between "check" and "insert"
        try (PreparedStatement ins = c.prepareStatement("INSERT INTO permit_naive(vendor_id, slot_id, shift) VALUES (?,?,?)")) {
            ins.setInt(1, vendorId);
            ins.setInt(2, slotId);
            ins.setString(3, SHIFT.name());
            ins.executeUpdate();
        }
        return true;
    }

    static int naiveHolders(int slotId) throws Exception {
        try (Connection c = Db.get(); PreparedStatement q = c.prepareStatement(
                "SELECT COUNT(*) FROM permit_naive WHERE slot_id = ? AND shift = ?")) {
            q.setInt(1, slotId);
            q.setString(2, SHIFT.name());
            try (ResultSet rs = q.executeQuery()) { rs.next(); return rs.getInt(1); }
        }
    }

    interface Claim { boolean run(int vendorId) throws Exception; }

    /** Starts one thread per vendor and releases them all at the same instant. */
    static void runRound(List<Integer> vendors, Claim claim) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(vendors.size());
        CountDownLatch ready = new CountDownLatch(vendors.size());
        CountDownLatch go = new CountDownLatch(1);
        for (int vendorId : vendors) {
            pool.submit(() -> {
                try {
                    ready.countDown();
                    go.await();
                    claim.run(vendorId);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
        ready.await();
        go.countDown();
        pool.shutdown();
        pool.awaitTermination(60, TimeUnit.SECONDS);
    }
}
