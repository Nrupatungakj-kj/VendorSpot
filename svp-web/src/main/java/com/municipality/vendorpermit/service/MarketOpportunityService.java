package com.municipality.vendorpermit.service;

import com.svp.model.Shift;
import com.svp.util.Db;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/**
 * Computes live vendor competition and opportunity indicators from real database
 * occupancy ({@code permit}, {@code application}, {@code slot}) combined with
 * advisory {@code slot_demand} estimates.
 *
 * <p>Matches {@code generate_synthetic_data.compute_competition_and_opportunity(...)}.
 * Never persists competition/opportunity scores and never modifies P1 allocation logic.</p>
 */
@Service
@Profile({"mysql-test", "mysql"})
public class MarketOpportunityService {

    public record OpportunityAssessment(
            int zoneId,
            Shift shift,
            boolean vendingAllowed,
            int totalSlots,
            int activeVendors,
            int pendingApplications,
            int availableSlots,
            double demandScore,
            String demandLevel,
            LocalDate scoredOn,
            double competitionRatio,
            String competitionLevel,
            double opportunityScore,
            String opportunityLevel,
            boolean notAProfitGuarantee
    ) {}

    public record ComputedScores(
            double competitionRatio,
            String competitionLevel,
            double opportunityScore,
            String opportunityLevel
    ) {}

    public static ComputedScores compute(
            boolean vendingAllowed,
            int totalSlots,
            int activeVendors,
            int pendingApplications,
            int availableSlots,
            double demandScore) {
        if (!vendingAllowed || totalSlots <= 0) {
            return new ComputedScores(0.0, "RESTRICTED", 0.0, "RESTRICTED");
        }

        int safeActive = Math.max(0, activeVendors);
        int safePending = Math.max(0, pendingApplications);
        int safeAvail = Math.max(0, Math.min(totalSlots, availableSlots));

        double compRatio = clamp((safeActive + 0.5 * safePending) / totalSlots, 0.0, 2.0);
        String compLevel;
        if (compRatio >= 0.85) {
            compLevel = "HIGH";
        } else if (compRatio >= 0.45) {
            compLevel = "MEDIUM";
        } else {
            compLevel = "LOW";
        }

        double roundedComp = round(compRatio, 3);
        if (safeAvail <= 0) {
            return new ComputedScores(roundedComp, compLevel, 0.0, "LOW");
        }

        double capacityRatio = clamp((double) safeAvail / totalSlots, 0.0, 1.0);
        double headroom = clamp(1.0 - compRatio, 0.0, 1.0) * 100.0;
        double safeDemand = Double.isFinite(demandScore) ? clamp(demandScore, 0.0, 100.0) : 0.0;
        double oppScore = round(0.50 * safeDemand + 0.30 * headroom + 0.20 * (capacityRatio * 100.0), 2);
        oppScore = clamp(oppScore, 0.0, 100.0);

        String oppLevel;
        if (oppScore >= 65.0) {
            oppLevel = "HIGH";
        } else if (oppScore >= 42.0) {
            oppLevel = "MEDIUM";
        } else {
            oppLevel = "LOW";
        }

        return new ComputedScores(roundedComp, compLevel, oppScore, oppLevel);
    }

    public OpportunityAssessment evaluateZoneShift(int zoneId, Shift shift) throws SQLException {
        try (Connection c = Db.get()) {
            boolean vendingAllowed;
            int totalSlots;
            String zoneSql = """
                    SELECT z.vending_allowed, COUNT(DISTINCT s.slot_id) AS total_slots
                    FROM zone z
                    LEFT JOIN slot s ON s.zone_id = z.zone_id
                    WHERE z.zone_id = ?
                    GROUP BY z.zone_id, z.vending_allowed
                    """;
            try (PreparedStatement ps = c.prepareStatement(zoneSql)) {
                ps.setInt(1, zoneId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return new OpportunityAssessment(
                                zoneId, shift, false, 0, 0, 0, 0,
                                0.0, "UNKNOWN", null,
                                0.0, "RESTRICTED", 0.0, "RESTRICTED", true);
                    }
                    vendingAllowed = rs.getBoolean("vending_allowed");
                    totalSlots = rs.getInt("total_slots");
                }
            }

            if (!vendingAllowed || totalSlots <= 0) {
                return new OpportunityAssessment(
                        zoneId, shift, vendingAllowed, totalSlots, 0, 0, 0,
                        0.0, "UNKNOWN", null,
                        0.0, "RESTRICTED", 0.0, "RESTRICTED", true);
            }

            // Distinct occupied slots holding a permit in this zone and shift (matches P1 holds_slot exclusivity,
            // including expired-but-still-held ACTIVE permits until expiry transition occurs)
            int occupiedSlots = 0;
            String occupiedSql = """
                    SELECT COUNT(DISTINCT p.slot_id)
                    FROM permit p
                    JOIN slot s ON s.slot_id = p.slot_id
                    WHERE s.zone_id = ?
                      AND p.shift = ?
                      AND p.holds_slot = 1
                    """;
            try (PreparedStatement ps = c.prepareStatement(occupiedSql)) {
                ps.setInt(1, zoneId);
                ps.setString(2, shift.name());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) occupiedSlots = rs.getInt(1);
                }
            }

            // Distinct active/reserved vendors holding a non-expired slot in this zone and shift
            int activeVendors = 0;
            String activeSql = """
                    SELECT COUNT(DISTINCT p.vendor_id)
                    FROM permit p
                    JOIN slot s ON s.slot_id = p.slot_id
                    WHERE s.zone_id = ?
                      AND p.shift = ?
                      AND p.holds_slot = 1
                      AND (p.status = 'RESERVED' OR (p.status = 'ACTIVE' AND p.end_date >= CURDATE()))
                    """;
            try (PreparedStatement ps = c.prepareStatement(activeSql)) {
                ps.setInt(1, zoneId);
                ps.setString(2, shift.name());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) activeVendors = rs.getInt(1);
                }
            }

            // Distinct submitted applications whose 1st choice targets this zone and shift
            int pendingApps = 0;
            String pendingSql = """
                    SELECT COUNT(DISTINCT a.app_id)
                    FROM application a
                    JOIN application_choice ac ON ac.app_id = a.app_id AND ac.rank_no = 1
                    JOIN slot s ON s.slot_id = ac.slot_id
                    WHERE s.zone_id = ?
                      AND ac.shift = ?
                      AND a.status = 'SUBMITTED'
                    """;
            try (PreparedStatement ps = c.prepareStatement(pendingSql)) {
                ps.setInt(1, zoneId);
                ps.setString(2, shift.name());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) pendingApps = rs.getInt(1);
                }
            }

            double demandScore = 0.0;
            String demandLevel = "UNKNOWN";
            LocalDate scoredOn = null;
            String demandSql = """
                    SELECT AVG(sd.demand_score) AS avg_score, MAX(sd.scored_on) AS max_scored_on
                    FROM slot_demand sd
                    JOIN slot s ON s.slot_id = sd.slot_id
                    WHERE s.zone_id = ? AND sd.shift = ?
                    """;
            try (PreparedStatement ps = c.prepareStatement(demandSql)) {
                ps.setInt(1, zoneId);
                ps.setString(2, shift.name());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getBigDecimal("avg_score") != null) {
                        demandScore = round(rs.getBigDecimal("avg_score").doubleValue(), 2);
                        demandLevel = DemandImportService.classifyLevel(demandScore);
                        if (rs.getDate("max_scored_on") != null) {
                            scoredOn = rs.getDate("max_scored_on").toLocalDate();
                        }
                    }
                }
            }

            int availableSlots = Math.max(0, totalSlots - occupiedSlots);
            ComputedScores scores = compute(true, totalSlots, activeVendors, pendingApps, availableSlots, demandScore);
            return new OpportunityAssessment(
                    zoneId, shift, true, totalSlots,
                    activeVendors, pendingApps, availableSlots,
                    demandScore, demandLevel, scoredOn,
                    scores.competitionRatio(), scores.competitionLevel(),
                    scores.opportunityScore(), scores.opportunityLevel(),
                    true
            );
        }
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }
}
