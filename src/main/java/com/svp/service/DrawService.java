
package com.svp.service;

import com.svp.dao.*;
import com.svp.model.*;
import com.svp.util.Db;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public final class DrawService {

    private DrawService() { }

    private record ScoredApplication(DrawApp app, double score) { }

    private record RankingResult(
            List<DrawApp> rankedApplications,
            List<DrawApp> ineligibleApplications
    ) { }

    /**
     * Ranks applications by their highest valid preference score.
     * Equal scores are shuffled using the supplied random seed.
     */
    private static RankingResult rankApplications(
            Connection c,
            List<DrawApp> applications,
            Window window,
            Random random
    ) throws SQLException {

        List<DrawApp> eligible = new ArrayList<>();
        List<DrawApp> ineligible = new ArrayList<>();

        // Pass 1: Identify applications having at least
        // one category-compatible preference.
        for (DrawApp app : applications) {

            if (app.choices() == null || app.choices().isEmpty()) {
                ineligible.add(app);
                continue;
            }

            boolean hasValidChoice = false;

            for (Choice choice : app.choices()) {

                if (AllocationScorer.scoreChoice(
                        c,
                        app,
                        choice,
                        window.permitStart(),
                        window.permitEnd(),
                        0
                ).isPresent()) {

                    hasValidChoice = true;
                    break;
                }
            }

            if (hasValidChoice) {
                eligible.add(app);
            } else {
                ineligible.add(app);
            }
        }

        // Pass 2: Calculate each application's highest score.
        int totalEligible = eligible.size();

        List<ScoredApplication> scored = new ArrayList<>();

        for (int i = 0; i < totalEligible; i++) {

            DrawApp app = eligible.get(i);

            double orderPoints;

            if (totalEligible == 1) {
                orderPoints = 15;
            } else {
                orderPoints = 15.0
                        * (totalEligible - 1 - i)
                        / (totalEligible - 1);
            }

            double highestScore = Double.NEGATIVE_INFINITY;

            for (Choice choice : app.choices()) {

                var result = AllocationScorer.scoreChoice(
                        c,
                        app,
                        choice,
                        window.permitStart(),
                        window.permitEnd(),
                        orderPoints
                );

                if (result.isPresent()) {
                    highestScore = Math.max(
                            highestScore,
                            result.getAsDouble()
                    );
                }
            }

            scored.add(new ScoredApplication(app, highestScore));
        }

        // Pass 3: Sort by descending score.
        scored.sort(
                (a, b) -> Double.compare(b.score(), a.score())
        );

        // Pass 4: Shuffle only equal-score groups.
        List<DrawApp> ranked = new ArrayList<>();

        int start = 0;

        while (start < scored.size()) {

            int end = start + 1;
            double groupScore = scored.get(start).score();

            while (end < scored.size()
                    && Double.compare(
                            scored.get(end).score(),
                            groupScore
                    ) == 0) {
                end++;
            }

            List<DrawApp> tiedGroup = new ArrayList<>();

            for (int i = start; i < end; i++) {
                tiedGroup.add(scored.get(i).app());
            }

            Collections.shuffle(tiedGroup, random);
            ranked.addAll(tiedGroup);

            start = end;
        }

        return new RankingResult(ranked, ineligible);
    }

    /**
     * Executes the allocation draw for one allocation window.
     */
    public static DrawResult runDraw(
            int windowId,
            Integer adminId,
            Long seedOrNull
    ) throws SQLException {

        try (Connection c = Db.get()) {

            c.setAutoCommit(false);

            try {

                // 1. Load and lock the allocation window.
                Window window = WindowDao.getForUpdate(c, windowId);

                if (window == null) {
                    throw new IllegalArgumentException(
                            "Allocation window does not exist: " + windowId
                    );
                }

                if (!"OPEN".equals(window.status())) {
                    throw new IllegalStateException(
                            "Only OPEN allocation windows can be drawn. "
                                    + "Current status: " + window.status()
                    );
                }

                // 2. Generate or reuse the random seed.
                long seed = (seedOrNull != null)
                        ? seedOrNull
                        : new SecureRandom().nextLong();

                Random random = new Random(seed);

                // 3. Load applications eligible for the draw.
                List<DrawApp> applications =
                        ApplicationDao.findForDraw(c, windowId);

                // 4. Rank applications.
                RankingResult rankingResult = rankApplications(
                        c,
                        applications,
                        window,
                        random
                );

                List<DrawApp> drawOrder =
                        rankingResult.rankedApplications();

                List<DrawApp> ineligibleApplications =
                        rankingResult.ineligibleApplications();

                List<Long> drawOrderAppIds = new ArrayList<>();

                int selected = 0;
                int waitlisted = 0;
                int ineligible = 0;

                // 5. Mark applications without a valid category
                // preference as INELIGIBLE.
                for (DrawApp app : ineligibleApplications) {

                    String reasonText =
                            "None of the selected preferences is compatible "
                                    + "with the vendor's category.";

                    ApplicationDao.setStatus(
                            c,
                            app.appId(),
                            "INELIGIBLE",
                            "NO_VALID_CATEGORY_PREFERENCE",
                            reasonText
                    );

                    AuditDao.log(
                            c,
                            "APPLICATION",
                            app.appId(),
                            "SUBMITTED",
                            "INELIGIBLE",
                            adminId,
                            reasonText
                    );

                    ineligible++;
                }

                // 6. Maintain separate waitlist positions
                // for each window + zone + shift.
                Map<String, Integer> nextPositions = new HashMap<>();

                // 7. Process applications in ranked draw order.
                int drawPosition = 0;

                for (DrawApp app : drawOrder) {

                    drawPosition++;
                    drawOrderAppIds.add(app.appId());

                    if (app.choices() == null || app.choices().isEmpty()) {
                        throw new IllegalStateException(
                                "Application " + app.appId()
                                        + " has no choices."
                        );
                    }

                    boolean finished = false;

                    int choiceRank = 0;

                    // Store the first category-compatible preference.
                    Choice firstValidChoice = null;

                    for (Choice choice : app.choices()) {

                        choiceRank++;

                        // 7A. Verify category compatibility before
                        // attempting to reserve the slot.
                        int zoneId = SlotDao.zoneIdOf(
                                c,
                                choice.slotId()
                        );

                        if (!ZoneCategoryDao.isCategoryAllowed(
                                c,
                                zoneId,
                                app.category()
                        )) {
                            continue;
                        }

                        // Remember the first valid preference.
                        if (firstValidChoice == null) {
                            firstValidChoice = choice;
                        }

                        // 7B. Attempt to reserve the slot.
                        HoldResult result = PermitDao.holdSlot(
                                c,
                                app.vendorId(),
                                choice.slotId(),
                                choice.shift(),
                                window.permitStart(),
                                window.permitEnd(),
                                app.appId()
                        );

                        // 7C. Reservation successful.
                        if (result == HoldResult.HELD) {

                            String reasonCode =
                                    "DRAWN_POSITION_" + drawPosition
                                            + "_CHOICE_" + choiceRank;

                            String reasonText =
                                    "Permit allocated at draw position "
                                            + drawPosition
                                            + " using preference "
                                            + choiceRank + ".";

                            ApplicationDao.setStatus(
                                    c,
                                    app.appId(),
                                    "SELECTED",
                                    reasonCode,
                                    reasonText
                            );

                            AuditDao.log(
                                    c,
                                    "APPLICATION",
                                    app.appId(),
                                    "SUBMITTED",
                                    "SELECTED",
                                    adminId,
                                    reasonText
                            );

                            selected++;
                            finished = true;
                            break;
                        }

                        // 7D. Vendor already holds another permit.
                        // Do not try other preferences or waitlist them.
                        if (result == HoldResult.VENDOR_ALREADY_HOLDS) {

                            String reasonText =
                                    "Vendor already holds an active or "
                                            + "reserved permit.";

                            ApplicationDao.setStatus(
                                    c,
                                    app.appId(),
                                    "INELIGIBLE",
                                    "ALREADY_HOLDS_PERMIT",
                                    reasonText
                            );

                            AuditDao.log(
                                    c,
                                    "APPLICATION",
                                    app.appId(),
                                    "SUBMITTED",
                                    "INELIGIBLE",
                                    adminId,
                                    reasonText
                            );

                            ineligible++;
                            finished = true;
                            break;
                        }

                        // 7E. SLOT_TAKEN:
                        // Try the next category-compatible preference.
                    }

                    // 8. If no preference was allocated,
                    // add the applicant to the correct waitlist.
                    if (!finished) {

                        if (firstValidChoice == null) {
                            throw new IllegalStateException(
                                    "No category-compatible preference "
                                            + "found for application "
                                            + app.appId()
                            );
                        }

                        int zoneId = SlotDao.zoneIdOf(
                                c,
                                firstValidChoice.slotId()
                        );

                        String key =
                                zoneId + ":" + firstValidChoice.shift();

                        int position;

                        if (nextPositions.containsKey(key)) {
                            position = nextPositions.get(key);
                        } else {
                            position = getNextWaitlistPosition(
                                    c,
                                    windowId,
                                    zoneId,
                                    firstValidChoice.shift()
                            );
                        }

                        WaitlistDao.add(
                                c,
                                app.appId(),
                                windowId,
                                zoneId,
                                firstValidChoice.shift(),
                                position
                        );

                        nextPositions.put(key, position + 1);

                        String reasonText =
                                "All category-compatible preferences were "
                                        + "unavailable. Applicant added to "
                                        + "the waiting list.";

                        ApplicationDao.setStatus(
                                c,
                                app.appId(),
                                "WAITLISTED",
                                "ALL_CHOICES_TAKEN",
                                reasonText
                        );

                        AuditDao.log(
                                c,
                                "APPLICATION",
                                app.appId(),
                                "SUBMITTED",
                                "WAITLISTED",
                                adminId,
                                reasonText
                        );

                        waitlisted++;
                    }
                }

                // 9. Save the seed and exact draw order.
                String orderCsv = drawOrderAppIds.stream()
                        .map(String::valueOf)
                        .collect(
                                java.util.stream.Collectors.joining(",")
                        );

                DrawLogDao.save(
                        c,
                        windowId,
                        seed,
                        orderCsv,
                        adminId
                );

                // 10. Mark the allocation window as DRAWN.
                WindowDao.setStatus(c, windowId, "DRAWN");

                AuditDao.log(
                        c,
                        "ALLOCATION_WINDOW",
                        windowId,
                        window.status(),
                        "DRAWN",
                        adminId,
                        "Allocation draw completed successfully."
                );

                // 11. Commit the complete draw transaction.
                c.commit();

                return new DrawResult(
                        seed,
                        selected,
                        waitlisted,
                        ineligible,
                        drawOrderAppIds
                );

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
     * Gets the next available waiting-list position
     * for a specific allocation window, zone and shift.
     */
    private static int getNextWaitlistPosition(
            Connection c,
            int windowId,
            int zoneId,
            Shift shift
    ) throws SQLException {

        String sql = """
                SELECT COALESCE(MAX(position), 0) + 1
                FROM waitlist
                WHERE window_id = ?
                  AND zone_id = ?
                  AND shift = ?
                  AND status = 'WAITING'
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setInt(1, windowId);
            ps.setInt(2, zoneId);
            ps.setString(3, shift.name());

            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
