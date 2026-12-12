
package com.svp.service;

import com.svp.model.EligibilityResult;
import com.svp.dao.ApplicationDao;
import com.svp.dao.AuditDao;
import com.svp.model.ApplicationSubmissionResult;
import com.svp.model.Choice;
import com.svp.model.EligibilityResult;
import com.svp.util.Db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

public final class ApplicationService {

    private ApplicationService() { }

    /**
     * Submits an application and its audit record
     * in one database transaction.
     */
    public static ApplicationSubmissionResult submit(
            int vendorId,
            int windowId,
            Integer preferredZoneId,
            List<Choice> choices) throws SQLException {

        if (choices == null || choices.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one slot preference is required."
            );
        }

        try (Connection c = Db.get()) {

            c.setAutoCommit(false);

            try {
                // 1. Check eligibility
                EligibilityResult eligibility =
                        EligibilityService.check(c, vendorId, windowId);

                if (!eligibility.eligible()) {
                    c.rollback();

                    return new ApplicationSubmissionResult(
                            null, eligibility
                    );
                }

                // 2. Save application and preferences
                long appId = ApplicationDao.create(
                        c,
                        vendorId,
                        windowId,
                        preferredZoneId,
                        choices
                );

                // 3. Record audit history
                AuditDao.log(
                        c,
                        "APPLICATION",
                        appId,
                        null,
                        "SUBMITTED",
                        vendorId,
                        "Vendor submitted an application."
                );

                // 4. Commit both operations
                c.commit();

                return new ApplicationSubmissionResult(
                        appId,
                        EligibilityResult.success()
                );

                        } catch (SQLException e) {

                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                // Handle a duplicate application caused by
                // simultaneous submission requests.
                if (Db.isDuplicateKey(e)) {

                    try (Connection checkConnection = Db.get()) {

                        if (ApplicationDao.hasApplication(
                                checkConnection, vendorId, windowId)) {

                            return new ApplicationSubmissionResult(
                                    null,
                                    EligibilityResult.rejected(
                                            "DUPLICATE_APPLICATION",
                                            "Vendor has already applied for this window."
                                    )
                            );
                        }
                    }
                }

                throw e;

            } catch (RuntimeException e) {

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
