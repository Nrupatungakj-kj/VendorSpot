package com.svp.service;

import com.svp.model.Shift;

import java.sql.SQLException;
import java.util.Optional;

/** Moves the next person in line into a slot that has just become free. */
public final class WaitlistService {
    private WaitlistService() { }

    /**
     * TODO (TASK 5)
     * Call this after a permit is CANCELLED, EXPIRED or REVOKED.
     *
     * Required behaviour (use ONE transaction, rollback on error):
     *  1. Find the zone of the freed slot (SlotDao.zoneIdOf).
     *  2. Loop: WaitlistDao.nextWaiting(zone, shift) gives the first vendor in line (it locks the row).
     *       - none left              -> commit and return Optional.empty()
     *       - try PermitDao.holdSlot for that vendor with the permit dates of THEIR window (WindowDao.get)
     *            HELD                 -> waitlist status PROMOTED, application SELECTED with reason code
     *                                    "PROMOTED_FROM_WAITLIST", audit row (WAITLISTED -> SELECTED),
     *                                    commit, return Optional.of(appId)
     *            VENDOR_ALREADY_HOLDS -> waitlist REMOVED, application INELIGIBLE ("ALREADY_HOLDS_PERMIT"),
     *                                    audit row, then try the next person in line
     *            SLOT_TAKEN           -> somebody else already filled it: stop, nothing to promote
     */
    public static Optional<Long> promoteForSlot(int slotId, Shift shift, Integer adminId) throws SQLException {
        throw new UnsupportedOperationException("TODO: implement WaitlistService.promoteForSlot (see TASKS.md, Task 5)");
    }
}
