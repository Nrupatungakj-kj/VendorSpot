
package com.svp.service;

import java.util.OptionalDouble;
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

/**
 * Ranks applications by their highest valid preference score.
 * Equal scores are shuffled using the supplied random seed.
 */
private record RankingResult(
        List<DrawApp> rankedApplications,
        List<DrawApp> ineligibleApplications
) { }
private static RankingResult rankApplications(
        Connection c,
        List<DrawApp> applications,
        Window window,
        Random random
) throws SQLException {

    List<DrawApp> eligible = new ArrayList<>();
    List<DrawApp> ineligible = new ArrayList<>();

    // Pass 1: Find applications with at least one
    // category-compatible preference.
    for (DrawApp app : applications) {

       if (app.choices() == null || app.choices().isEmpty()) {
    ineligible.add(app);
    continue;
}

        boolean hasValidChoice = false;

        for (Choice choice : app.choices()) {

            if (AllocationScorer.scoreChoice(
                    c, app, choice,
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
                    c, app, choice,
                    window.permitStart(),
                    window.permitEnd(),
                    orderPoints
            );

            if (result.isPresent()) {
                highestScore = Math.max(
                        highestScore, result.getAsDouble()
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
                        scored.get(end).score(), groupScore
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

    public static DrawResult runDraw(
            int windowId, Integer adminId, Long seedOrNull
    ) throws SQLException {

        try (Connection c = Db.get()) {

            c.setAutoCommit(false);

            try {
                // 1. Load and validate the allocation window.
                Window window = WindowDao.get(c, windowId);

                if (window == null) {
                    throw new IllegalArgumentException(
                            "Allocation window does not exist: " + windowId
                    );
                }

                if ("DRAWN".equals(window.status())) {
                    throw new IllegalStateException(
                            "This allocation window has already been drawn."
                    );
                }

                // 2. Generate or reuse the random seed.
                long seed = (seedOrNull != null)
                        ? seedOrNull
                        : new SecureRandom().nextLong();

                Random random = new Random(seed);

                // 3. Load eligible applications.
                List<DrawApp> applications =
                        ApplicationDao.findForDraw(c, windowId);

            // 4. Rank applications using suitability scores
// and seeded random tie-breaking.
RankingResult rankingResult = rankApplications(
        c, applications, window, random
);

List<DrawApp> drawOrder = rankingResult.rankedApplications();
List<DrawApp> ineligibleApplications =
        rankingResult.ineligibleApplications();
                List<Long> drawOrderAppIds = new ArrayList<>();

                int selected = 0;
                int waitlisted = 0;
                int ineligible = 0;
                // Mark applications with no valid category preference as ineligible.
for (DrawApp app : ineligibleApplications) {

    String reasonCode = "NO_VALID_CATEGORY_PREFERENCE";

    String reasonText =
            "None of the selected preferences is compatible "
            + "with the vendor's category.";

    ApplicationDao.setStatus(
            c,
            app.appId(),
            "INELIGIBLE",
            reasonCode,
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

                // Keep separate waiting positions for each zone + shift.
                Map<String, Integer> nextPositions = new HashMap<>();

                // 6. Process applications in draw order.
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
                    boolean blockedByExistingPermit = false;
                    boolean encounteredTakenSlot = false;
                    int choiceRank = 0;

                    for (Choice choice : app.choices()) {

                        choiceRank++;

                        HoldResult result = PermitDao.holdSlot(
                                c,
                                app.vendorId(),
                                choice.slotId(),
                                choice.shift(),
                                window.permitStart(),
                                window.permitEnd(),
                                app.appId()
                        );

                        if (result == HoldResult.HELD) {

                            String reasonCode =
                                    "DRAWN_POSITION_" + drawPosition
                                    + "_CHOICE_" + choiceRank;

                            String reasonText =
                                    "Permit allocated at draw position "
                                    + drawPosition
                                    + " using preference " + choiceRank + ".";

                            ApplicationDao.setStatus(
                                    c, app.appId(), "SELECTED",
                                    reasonCode, reasonText
                            );

                            AuditDao.log(
                                    c, "APPLICATION", app.appId(),
                                    "SUBMITTED", "SELECTED",
                                    adminId, reasonText
                            );

                            selected++;
                            finished = true;
                            break;
                        }

              if (result == HoldResult.VENDOR_ALREADY_HOLDS) {
                blockedByExistingPermit = true;

    // This shift is unavailable to the vendor.
    // Continue trying the next preference instead of
    // rejecting the entire application.
    continue;
}
 if (result == HoldResult.SLOT_TAKEN) {
    encounteredTakenSlot = true;
    continue;
}                       // SLOT_TAKEN: try the next preference.
                    }
if (!finished && blockedByExistingPermit && !encounteredTakenSlot) {
    ApplicationDao.setStatus(
            c, app.appId(), "INELIGIBLE",
            "ALREADY_HOLDS_PERMIT",
            "Vendor already holds a permit for the requested shift."
    );

  AuditDao.log(
        c,
        "APPLICATION",
        app.appId(),
        "SUBMITTED",
        "INELIGIBLE",
        adminId,
        "Vendor already holds a permit for the requested shift."
);
    ineligible++;
    finished = true;
}
                    // 7. If no choice was allocated, add the applicant to waitlist.
                    if (!finished) {

                        Choice firstChoice = app.choices().get(0);

                        int zoneId = SlotDao.zoneIdOf(
                                c, firstChoice.slotId()
                        );

                        String key = zoneId + ":" + firstChoice.shift();

                       int position;

if (nextPositions.containsKey(key)) {
    position = nextPositions.get(key); 
} else {
    position = getNextWaitlistPosition(
            c, zoneId, firstChoice.shift()
    );
}

                        WaitlistDao.add(
                                c,
                                app.appId(),
                                windowId,
                                zoneId,
                                firstChoice.shift(),
                                position
                        );

                        nextPositions.put(key, position + 1);

                        String reasonCode = "ALL_CHOICES_TAKEN";
                        String reasonText =
                                "All selected preferences were unavailable. "
                                + "Applicant added to the waiting list.";

                        ApplicationDao.setStatus(
                                c, app.appId(), "WAITLISTED",
                                reasonCode, reasonText
                        );

                        AuditDao.log(
                                c, "APPLICATION", app.appId(),
                                "SUBMITTED", "WAITLISTED",
                                adminId, reasonText
                        );

                        waitlisted++;
                    }
                }

                // 8. Save the seed and exact draw order.
                String orderCsv = drawOrderAppIds.stream()
                        .map(String::valueOf)
                        .collect(java.util.stream.Collectors.joining(","));

                DrawLogDao.save(
                        c, windowId, seed, orderCsv, adminId
                );

                // 9. Mark the window as drawn and audit the change.
                WindowDao.setStatus(c, windowId, "DRAWN");

                AuditDao.log(
                        c, "ALLOCATION_WINDOW", windowId,
                        window.status(), "DRAWN",
                        adminId, "Allocation draw completed successfully."
                );

                // 10. Commit everything together.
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

    private static int getNextWaitlistPosition(
            Connection c, int zoneId, Shift shift
    ) throws SQLException {

        String sql = """
                SELECT COALESCE(MAX(position), 0) + 1
                FROM waitlist
                WHERE zone_id = ?
                  AND shift = ?
                  AND status = 'WAITING'
                """;

        try (PreparedStatement ps = c.prepareStatement(sql)) {

            ps.setInt(1, zoneId);
            ps.setString(2, shift.name());

            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
