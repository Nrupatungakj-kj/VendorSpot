
package com.svp.service;

import com.svp.dao.ApplicationDao;
import com.svp.dao.AuditDao;
import com.svp.dao.HoldResult;
import com.svp.dao.PermitDao;
import com.svp.dao.SlotDao;
import com.svp.dao.WaitlistDao;
import com.svp.dao.WindowDao;
import com.svp.model.Shift;
import com.svp.model.WaitRow;
import com.svp.model.Window;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/** Moves the next person in a specific window's queue into a free slot. */
public final class WaitlistService {

    private WaitlistService() { }

    /**
     * Opens and manages its own transaction.
     */
    public static Optional<Long> promoteForSlot(
            int windowId, int slotId, Shift shift,
            Integer adminId) throws SQLException {

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);

            try {
                Optional<Long> result =
                        promoteForSlot(c, windowId, slotId, shift, adminId);

                c.commit();
                return result;

            } catch (SQLException | RuntimeException | Error e) {
                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
        }
    }

    /**
     * Promotes a waiting vendor from a specific allocation window.
     *
     * Does not commit or roll back.
     * The calling service owns the transaction.
     */
    public static Optional<Long> promoteForSlot(
            Connection c, int windowId, int slotId,
            Shift shift, Integer adminId) throws SQLException {

        int zoneId = SlotDao.zoneIdOf(c, slotId);

        Window window = WindowDao.get(c, windowId);

        if (window == null) {
            throw new SQLException(
                    "Allocation window not found: " + windowId);
        }

        while (true) {

            Optional<WaitRow> next =
                    WaitlistDao.nextWaiting(c, windowId, zoneId, shift);

            if (next.isEmpty()) {
                return Optional.empty();
            }

            WaitRow row = next.get();

            HoldResult result = PermitDao.holdSlot(
                    c,
                    row.vendorId(),
                    slotId,
                    shift,
                    window.permitStart(),
                    window.permitEnd(),
                    row.appId()
            );

            if (result == HoldResult.HELD) {

                WaitlistDao.setStatus(c, row.waitId(), "PROMOTED");

                ApplicationDao.setStatus(
                        c,
                        row.appId(),
                        "SELECTED",
                        "PROMOTED_FROM_WAITLIST",
                        "Promoted from the waitlist."
                );

                AuditDao.log(
                        c,
                        "APPLICATION",
                        row.appId(),
                        "WAITLISTED",
                        "SELECTED",
                        adminId,
                        "Vendor promoted from waitlist."
                );

                return Optional.of(row.appId());
            }

            if (result == HoldResult.VENDOR_ALREADY_HOLDS) {

                WaitlistDao.setStatus(c, row.waitId(), "REMOVED");

                ApplicationDao.setStatus(
                        c,
                        row.appId(),
                        "INELIGIBLE",
                        "ALREADY_HOLDS_PERMIT",
                        "Vendor already holds another permit."
                );

                AuditDao.log(
                        c,
                        "APPLICATION",
                        row.appId(),
                        "WAITLISTED",
                        "INELIGIBLE",
                        adminId,
                        "Removed from waitlist because vendor already holds a permit."
                );

                continue;
            }

            if (result == HoldResult.SLOT_TAKEN) {
                return Optional.empty();
            }
        }
    }
}
