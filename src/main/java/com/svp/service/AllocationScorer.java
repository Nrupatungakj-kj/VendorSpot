
package com.svp.service;

import com.svp.dao.PermitDao;
import com.svp.dao.SlotDao;
import com.svp.dao.ZoneCategoryDao;
import com.svp.model.Choice;
import com.svp.model.DrawApp;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.OptionalDouble;

public final class AllocationScorer {

    private AllocationScorer() { }

    /**
     * Calculates the suitability score for one application choice.
     *
     * Returns an empty result if the vendor's category
     * is not allowed in the selected slot's zone.
     */
    public static OptionalDouble scoreChoice(
            Connection c,
            DrawApp app,
            Choice choice,
            LocalDate permitStart,
            LocalDate permitEnd,
            double applicationOrderPoints
    ) throws SQLException {

        // Find which zone the selected slot belongs to.
        int zoneId = SlotDao.zoneIdOf(c, choice.slotId());

        // Category compatibility: 40 points.
        // An incompatible choice is not considered valid.
        if (!ZoneCategoryDao.isCategoryAllowed(
                c, zoneId, app.category())) {
            return OptionalDouble.empty();
        }

        double score = 40;

        // Preferred zone: 20 points.
        if (app.preferredZoneId() != null
                && app.preferredZoneId() == zoneId) {
            score += 20;
        }

        // No overlapping permit conflict for the same shift: 15 points.
        boolean hasConflict = PermitDao.hasScheduleConflict(
                c,
                app.vendorId(),
                choice.shift(),
                permitStart,
                permitEnd
        );

        if (!hasConflict) {
            score += 15;
        }

        // Application order: 0 to 15 points.
        score += applicationOrderPoints;

        // Verification: 10 points.
        // findForDraw() currently loads only VERIFIED vendors.
        score += 10;

        return OptionalDouble.of(score);
    }
}
