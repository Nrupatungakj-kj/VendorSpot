package com.municipality.vendorpermit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.municipality.vendorpermit.service.DemandImportService;
import com.municipality.vendorpermit.service.MarketOpportunityService;
import com.svp.model.Shift;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MySqlCiTestDatabaseGuard.class)
@SpringBootTest
@ActiveProfiles("mysql-test")
@EnabledIfEnvironmentVariable(named = "SVP_CI_DB_PASSWORD", matches = ".+")
class MySqlDemandAndOpportunityIntegrationTest {

    @Autowired
    private DemandImportService demandImportService;

    @Autowired
    private MarketOpportunityService marketOpportunityService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @TempDir
    Path tempDir;

    private Path realSlotArtifact() {
        return Path.of("..", "ml", "artifacts", "slot_demand_export.json");
    }

    private Path realCategoryArtifact() {
        return Path.of("..", "ml", "artifacts", "category_demand_export.json");
    }

    @Test
    void demandImportIdempotentAndValidatesAllRules() throws Exception {
        String dbName = jdbcTemplate.queryForObject("SELECT DATABASE()", String.class);
        assertThat(dbName).isEqualTo("svp_ci_test");

        // 1. Valid 72-row import from the real generated JSON artifacts
        DemandImportService.ImportResult r1 = demandImportService.importFromPaths(
                realSlotArtifact(), realCategoryArtifact());
        assertThat(r1.zoneShiftRecords()).isEqualTo(10);
        assertThat(r1.slotRowsUpserted()).isEqualTo(72);

        Integer totalRows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM slot_demand", Integer.class);
        assertThat(totalRows).isEqualTo(72);

        Integer zone4Rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM slot_demand sd JOIN slot s ON s.slot_id = sd.slot_id WHERE s.zone_id = 4",
                Integer.class);
        assertThat(zone4Rows).isZero();

        // 2. Duplicate re-import is idempotent (still 72 rows)
        DemandImportService.ImportResult r2 = demandImportService.importFromPaths(
                realSlotArtifact(), realCategoryArtifact());
        assertThat(r2.slotRowsUpserted()).isEqualTo(72);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM slot_demand", Integer.class))
                .isEqualTo(72);

        // 3. Mismatched artifact timestamps rejected
        ObjectNode slotJson = (ObjectNode) objectMapper.readTree(Files.readString(realSlotArtifact()));
        ObjectNode catJson = (ObjectNode) objectMapper.readTree(Files.readString(realCategoryArtifact()));
        ObjectNode badTsCat = catJson.deepCopy();
        badTsCat.put("generated_at", "2020-01-01T00:00:00Z");
        Path badTsCatPath = writeTemp("bad_ts_cat.json", badTsCat);
        assertThatThrownBy(() -> demandImportService.importFromPaths(realSlotArtifact(), badTsCatPath))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("generated_at");

        // 4. Mismatched model version rejected
        ObjectNode badVerSlot = slotJson.deepCopy();
        badVerSlot.put("model_version", "unknown-v9");
        Path badVerSlotPath = writeTemp("bad_ver_slot.json", badVerSlot);
        assertThatThrownBy(() -> demandImportService.importFromPaths(badVerSlotPath, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version");

        // 5. Malformed JSON rejected
        Path malformedPath = tempDir.resolve("malformed.json");
        Files.writeString(malformedPath, "{not valid json");
        assertThatThrownBy(() -> demandImportService.importFromPaths(malformedPath, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Malformed JSON");

        // 6. Missing category artifact rejected
        assertThatThrownBy(() -> demandImportService.importFromPaths(realSlotArtifact(), tempDir.resolve("missing.json")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not found");

        // 7. Missing zone rejected
        ObjectNode missingZone = slotJson.deepCopy();
        ((ArrayNode) missingZone.get("zones")).remove(0);
        Path missingZonePath = writeTemp("missing_zone.json", missingZone);
        assertThatThrownBy(() -> demandImportService.importFromPaths(missingZonePath, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class);

        // 8. Restricted Zone 4 rejected
        ObjectNode withZone4 = slotJson.deepCopy();
        ObjectNode z4 = objectMapper.createObjectNode();
        z4.put("zone_id", 4);
        z4.put("zone_name", "School Gate");
        z4.put("area_type", "SCHOOL");
        z4.put("vending_allowed", false);
        z4.putArray("allowed_categories");
        z4.putArray("shifts").addObject().put("shift", "MORNING").put("demand_score", 50.0).put("demand_level", "MEDIUM");
        ((ArrayNode) withZone4.get("zones")).add(z4);
        Path withZone4Path = writeTemp("with_zone4.json", withZone4);
        assertThatThrownBy(() -> demandImportService.importFromPaths(withZone4Path, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Restricted zone");

        // 9. Out-of-range score rejected
        ObjectNode badScore = slotJson.deepCopy();
        ((ObjectNode) badScore.get("zones").get(0).get("shifts").get(0)).put("demand_score", 150.0);
        Path badScorePath = writeTemp("bad_score.json", badScore);
        assertThatThrownBy(() -> demandImportService.importFromPaths(badScorePath, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("out of range");

        // 10. Incorrect demand_level rejected
        ObjectNode badLevel = slotJson.deepCopy();
        ((ObjectNode) badLevel.get("zones").get(0).get("shifts").get(0)).put("demand_score", 55.0).put("demand_level", "HIGH");
        Path badLevelPath = writeTemp("bad_level.json", badLevel);
        assertThatThrownBy(() -> demandImportService.importFromPaths(badLevelPath, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("demand_level mismatch");

        // 11. Duplicate zone/shift record rejected
        ObjectNode dupShift = slotJson.deepCopy();
        ArrayNode shifts = (ArrayNode) dupShift.get("zones").get(0).get("shifts");
        shifts.add(shifts.get(0).deepCopy());
        Path dupShiftPath = writeTemp("dup_shift.json", dupShift);
        assertThatThrownBy(() -> demandImportService.importFromPaths(dupShiftPath, realCategoryArtifact()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate");

        // 12. Ensure no partial writes occurred from any failed import
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM slot_demand", Integer.class))
                .isEqualTo(72);
    }

    @Test
    void marketOpportunityPureRulesAndLiveQueries() throws Exception {
        // Pure formula checks
        var low = MarketOpportunityService.compute(true, 10, 2, 1, 8, 60.0);
        assertThat(low.competitionLevel()).isEqualTo("LOW");
        assertThat(low.opportunityScore()).isBetween(0.0, 100.0);

        var med = MarketOpportunityService.compute(true, 10, 5, 2, 5, 60.0);
        assertThat(med.competitionLevel()).isEqualTo("MEDIUM");

        var high = MarketOpportunityService.compute(true, 10, 9, 2, 1, 60.0);
        assertThat(high.competitionLevel()).isEqualTo("HIGH");

        var zeroAvail = MarketOpportunityService.compute(true, 6, 6, 2, 0, 95.0);
        assertThat(zeroAvail.opportunityScore()).isZero();
        assertThat(zeroAvail.opportunityLevel()).isEqualTo("LOW");

        var restricted = MarketOpportunityService.compute(false, 4, 0, 0, 4, 80.0);
        assertThat(restricted.competitionLevel()).isEqualTo("RESTRICTED");
        assertThat(restricted.opportunityLevel()).isEqualTo("RESTRICTED");
        assertThat(restricted.opportunityScore()).isZero();

        var zeroSlots = MarketOpportunityService.compute(true, 0, 0, 0, 0, 80.0);
        assertThat(zeroSlots.opportunityLevel()).isEqualTo("RESTRICTED");

        var negInputs = MarketOpportunityService.compute(true, 6, -4, -2, 10, 80.0);
        assertThat(negInputs.competitionRatio()).isZero();
        assertThat(negInputs.opportunityScore()).isBetween(0.0, 100.0);

        // Live DB checks: restricted Zone 4
        var z4 = marketOpportunityService.evaluateZoneShift(4, Shift.MORNING);
        assertThat(z4.vendingAllowed()).isFalse();
        assertThat(z4.opportunityLevel()).isEqualTo("RESTRICTED");
        assertThat(z4.notAProfitGuarantee()).isTrue();

        // Live DB checks: expired/revoked/surrendered permits excluded from active occupancy
        Integer tempVendorId = null;
        try {
            jdbcTemplate.update(
                    "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES ('Opp Test', 'opp_test@svp.local', '9777700001', 'h', 'VENDOR', 1)");
            tempVendorId = jdbcTemplate.queryForObject(
                    "SELECT user_id FROM users WHERE email = 'opp_test@svp.local'", Integer.class);
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-OPP-EXP', ?, 29, 'MORNING', ?, ?, 'EXPIRED')",
                    tempVendorId, Date.valueOf(LocalDate.now().minusYears(1)), Date.valueOf(LocalDate.now().minusDays(2)));
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-OPP-REV', ?, 30, 'MORNING', ?, ?, 'REVOKED')",
                    tempVendorId, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(30)));
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-OPP-CAN', ?, 31, 'MORNING', ?, ?, 'CANCELLED')",
                    tempVendorId, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(30)));

            var z5Before = marketOpportunityService.evaluateZoneShift(5, Shift.MORNING);
            assertThat(z5Before.activeVendors()).isZero();
            assertThat(z5Before.totalSlots()).isEqualTo(6);
            assertThat(z5Before.availableSlots()).isEqualTo(6);

            // Insert 1 ACTIVE permit on Zone 5 MORNING -> activeVendors becomes 1, availableSlots 5
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-OPP-ACT', ?, 29, 'MORNING', ?, ?, 'ACTIVE')",
                    tempVendorId, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(90)));

            var z5After = marketOpportunityService.evaluateZoneShift(5, Shift.MORNING);
            assertThat(z5After.activeVendors()).isEqualTo(1);
            assertThat(z5After.availableSlots()).isEqualTo(5);

            // Zone 5 EVENING unaffected
            var z5Eve = marketOpportunityService.evaluateZoneShift(5, Shift.EVENING);
            assertThat(z5Eve.activeVendors()).isZero();
        } finally {
            if (tempVendorId != null) {
                jdbcTemplate.update("DELETE FROM permit WHERE vendor_id = ?", tempVendorId);
                jdbcTemplate.update("DELETE FROM users WHERE user_id = ?", tempVendorId);
            }
        }
    }

    @Test
    void liveFilteringOccupiedSlotsAndPendingApplicationIsolation() throws Exception {
        Integer u1 = null, u2 = null, u3 = null, u4 = null, u5 = null, u6 = null, u7 = null;
        Integer winId = null;
        try {
            u1 = insertTempUser("opp_iso_1@svp.local", "9777700101");
            u2 = insertTempUser("opp_iso_2@svp.local", "9777700102");
            u3 = insertTempUser("opp_iso_3@svp.local", "9777700103");
            u4 = insertTempUser("opp_iso_4@svp.local", "9777700104");
            u5 = insertTempUser("opp_iso_5@svp.local", "9777700105");
            u6 = insertTempUser("opp_iso_6@svp.local", "9777700106");
            u7 = insertTempUser("opp_iso_7@svp.local", "9777700107");

            jdbcTemplate.update(
                    "INSERT INTO allocation_window (name, status, permit_start, permit_end) VALUES ('Opp Iso Window', 'OPEN', ?, ?)",
                    Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(180)));
            winId = jdbcTemplate.queryForObject(
                    "SELECT window_id FROM allocation_window WHERE name = 'Opp Iso Window' ORDER BY window_id DESC LIMIT 1",
                    Integer.class);

            // Zone 1 slot 8 MORNING: active vendor u1 (must NOT affect Zone 2 or Zone 1 EVENING)
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-ISO-Z1M', ?, 8, 'MORNING', ?, ?, 'ACTIVE')",
                    u1, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(90)));

            // Zone 1 slot 9 MORNING: RESERVED permit (holds_slot=1) for u2
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-ISO-Z1RES', ?, 9, 'MORNING', ?, ?, 'RESERVED')",
                    u2, Date.valueOf(LocalDate.now()), Date.valueOf(LocalDate.now().plusDays(90)));

            // Zone 1 slot 10 MORNING: EXPIRED-but-still-held ACTIVE permit (holds_slot=1) for u3
            // Excluded from activeVendors (end_date < CURDATE()), MUST still reduce availableSlots!
            jdbcTemplate.update(
                    "INSERT INTO permit (permit_number, vendor_id, slot_id, shift, start_date, end_date, status) VALUES ('SVP-ISO-Z1PAST', ?, 10, 'MORNING', ?, ?, 'ACTIVE')",
                    u3, Date.valueOf(LocalDate.now().minusYears(1)), Date.valueOf(LocalDate.now().minusDays(2)));

            // Pending SUBMITTED app for u4: rank 1 = Zone 1 slot 1 MORNING, rank 2 = Zone 2 slot 11 EVENING
            long appSubmitted = insertApp(u4, winId, 1, "SUBMITTED");
            jdbcTemplate.update("INSERT INTO application_choice (app_id, rank_no, slot_id, shift) VALUES (?, 1, 1, 'MORNING')", appSubmitted);
            jdbcTemplate.update("INSERT INTO application_choice (app_id, rank_no, slot_id, shift) VALUES (?, 2, 11, 'EVENING')", appSubmitted);

            // Non-SUBMITTED apps targeting Zone 1 slot 2 MORNING (must be excluded; 1 vendor per window per P1 UNIQUE constraint)
            int[] nonPendingUsers = {u5, u6, u7};
            String[] nonPendingStatuses = {"REJECTED", "WAITLISTED", "APPROVED"};
            for (int i = 0; i < nonPendingStatuses.length; i++) {
                long appId = insertApp(nonPendingUsers[i], winId, 1, nonPendingStatuses[i]);
                jdbcTemplate.update("INSERT INTO application_choice (app_id, rank_no, slot_id, shift) VALUES (?, 1, 2, 'MORNING')", appId);
            }

            // Zone 1 MORNING: total=10, activeVendors=2 (u1 ACTIVE + u2 RESERVED; u3 excluded as past-due),
            // occupiedSlots=3 (slots 8,9,10 all holds_slot=1) -> availableSlots=7, pendingApps=1 (appSubmitted only)
            var z1m = marketOpportunityService.evaluateZoneShift(1, Shift.MORNING);
            assertThat(z1m.totalSlots()).isEqualTo(10);
            assertThat(z1m.activeVendors()).isEqualTo(2);
            assertThat(z1m.availableSlots()).isEqualTo(7);
            assertThat(z1m.pendingApplications()).isEqualTo(1);

            // Zone 1 EVENING unaffected by MORNING permits/apps
            var z1e = marketOpportunityService.evaluateZoneShift(1, Shift.EVENING);
            assertThat(z1e.activeVendors()).isZero();
            assertThat(z1e.availableSlots()).isEqualTo(10);
            assertThat(z1e.pendingApplications()).isZero();

            // Zone 2 MORNING & EVENING unaffected by Zone 1 active vendor or rank-2 choice
            var z2m = marketOpportunityService.evaluateZoneShift(2, Shift.MORNING);
            assertThat(z2m.activeVendors()).isZero();
            assertThat(z2m.availableSlots()).isEqualTo(8);
            assertThat(z2m.pendingApplications()).isZero();

            var z2e = marketOpportunityService.evaluateZoneShift(2, Shift.EVENING);
            assertThat(z2e.activeVendors()).isZero();
            assertThat(z2e.availableSlots()).isEqualTo(8);
            assertThat(z2e.pendingApplications()).isZero();

            // Restricted Zone 4 remains RESTRICTED
            var z4 = marketOpportunityService.evaluateZoneShift(4, Shift.MORNING);
            assertThat(z4.opportunityLevel()).isEqualTo("RESTRICTED");
            assertThat(z4.opportunityScore()).isZero();
        } finally {
            if (winId != null) {
                jdbcTemplate.update("DELETE FROM application WHERE window_id = ?", winId);
                jdbcTemplate.update("DELETE FROM allocation_window WHERE window_id = ?", winId);
            }
            for (Integer uid : new Integer[]{u1, u2, u3, u4, u5, u6, u7}) {
                if (uid != null) {
                    jdbcTemplate.update("DELETE FROM permit WHERE vendor_id = ?", uid);
                    jdbcTemplate.update("DELETE FROM users WHERE user_id = ?", uid);
                }
            }
        }
    }

    private Integer insertTempUser(String email, String phone) {
        jdbcTemplate.update(
                "INSERT INTO users (full_name, email, phone, password_hash, role, enabled) VALUES ('Opp Iso', ?, ?, 'h', 'VENDOR', 1)",
                email, phone);
        return jdbcTemplate.queryForObject("SELECT user_id FROM users WHERE email = ?", Integer.class, email);
    }

    private long insertApp(int vendorId, int windowId, int zoneId, String status) {
        var kh = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO application (vendor_id, window_id, preferred_zone_id, status) VALUES (?, ?, ?, ?)",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, vendorId);
            ps.setInt(2, windowId);
            ps.setInt(3, zoneId);
            ps.setString(4, status);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Path writeTemp(String filename, ObjectNode node) throws Exception {
        Path path = tempDir.resolve(filename);
        Files.writeString(path, objectMapper.writeValueAsString(node));
        return path;
    }
}
