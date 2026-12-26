
package com.svp.service;

import com.svp.dao.AuditDao;
import com.svp.dao.PermitDao;
import com.svp.model.Permit;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import java.util.Set;

/**
 * Handles permit cancellation, expiry and revocation.
 */
public final class PermitService {

    private PermitService() { }

    private static final Set<String> RELEASE_STATUSES =
            Set.of("CANCELLED", "EXPIRED", "REVOKED");

    /**
     * Releases a permit and attempts waitlist promotion.
     *
     * Both operations use one database transaction.
     *
     * @return the promoted application ID, or empty if nobody was promoted
     */
    public static Optional<Long> releasePermit(
            long permitId,
            String newStatus,
            Integer adminId
    ) throws SQLException {

        if (newStatus == null ||
                !RELEASE_STATUSES.contains(newStatus)) {
            throw new IllegalArgumentException(
                    "Status must be CANCELLED, EXPIRED or REVOKED.");
        }

        try (Connection c = Db.get()) {

            c.setAutoCommit(false);

            try {
                // 1. Retrieve and lock the permit.
                Permit permit = PermitDao.findByIdForUpdate(c, permitId)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Permit not found: " + permitId));

                // 2. Only RESERVED or ACTIVE permits can be released.
                if (!permit.status().equals("RESERVED")
                        && !permit.status().equals("ACTIVE")) {
                    throw new IllegalStateException(
                            "Cannot release permit with status: "
                                    + permit.status());
                }

                // 3. Change permit status.
                PermitDao.setStatus(c, permitId, newStatus);

                // 4. Record the permit status change.
                AuditDao.log(
                        c,
                        "PERMIT",
                        permitId,
                        permit.status(),
                        newStatus,
                        adminId,
                        "Permit status changed to " + newStatus + "."
                );

                // 5. Promote only from the permit's originating allocation window.
// Manually created permits have no window, so skip automatic promotion.
Optional<Long> promoted = Optional.empty();

if (permit.windowId() != null) {
    promoted = WaitlistService.promoteForSlot(
            c,
            permit.windowId(),
            permit.slotId(),
            permit.shift(),
            adminId
    );
}

                // 6. Commit cancellation and promotion together.
                c.commit();

                return promoted;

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
}
