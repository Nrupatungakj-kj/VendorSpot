package com.municipality.vendorpermit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svp.util.Db;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates and imports synthetic zone/shift aggregate demand predictions from
 * {@code ml/artifacts/slot_demand_export.json} into {@code slot_demand} inside a
 * single JDBC transaction.
 *
 * <p>Advisory only: never modifies P1 eligibility, allocation, or permit tables.</p>
 */
@Service
@Profile({"mysql-test", "mysql"})
public class DemandImportService {

    public static final String EXPECTED_MODEL_VERSION = "rf-synth-v1";
    public static final int EXPECTED_ZONE_SHIFT_RECORDS = 10;

    public record ImportResult(
            String modelVersion,
            String generatedAt,
            LocalDate scoredOn,
            int zoneShiftRecords,
            int slotRowsUpserted
    ) {}

    private record ZoneShiftDemand(int zoneId, String shift, BigDecimal score, String level) {}

    private record DbZoneInfo(int zoneId, String name, String areaType, boolean vendingAllowed, Set<String> allowedCategories) {}

    private final ObjectMapper objectMapper;
    private final Path slotExportPath;
    private final Path categoryExportPath;

    public DemandImportService(
            ObjectMapper objectMapper,
            @Value("${app.ai.slot-demand-export-path:../ml/artifacts/slot_demand_export.json}") String slotExportPath,
            @Value("${app.ai.category-demand-export-path:../ml/artifacts/category_demand_export.json}") String categoryExportPath) {
        this.objectMapper = objectMapper;
        this.slotExportPath = Path.of(slotExportPath);
        this.categoryExportPath = Path.of(categoryExportPath);
    }

    public ImportResult importConfiguredArtifacts() throws IOException, SQLException {
        return importFromPaths(slotExportPath, categoryExportPath);
    }

    public ImportResult importFromPaths(Path slotPath, Path categoryPath) throws IOException, SQLException {
        if (slotPath == null || !Files.isRegularFile(slotPath)) {
            throw new IllegalArgumentException("Slot demand export file not found.");
        }
        if (categoryPath == null || !Files.isRegularFile(categoryPath)) {
            throw new IllegalArgumentException("Category demand export file not found.");
        }

        JsonNode slotRoot = parseJson(slotPath);
        JsonNode catRoot = parseJson(categoryPath);
        validateSharedMetadata(slotRoot, catRoot);

        LocalDate scoredOn = parseScoredOn(slotRoot);
        List<ZoneShiftDemand> parsedAggregates = parseAndValidateAggregates(slotRoot);

        try (Connection c = Db.get()) {
            boolean prevAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                Map<Integer, DbZoneInfo> dbZones = loadDbZones(c);
                validateAgainstDbZones(slotRoot, dbZones, parsedAggregates);
                int upserted = upsertSlotDemandRows(c, parsedAggregates, scoredOn);
                c.commit();
                return new ImportResult(
                        slotRoot.get("model_version").asText(),
                        slotRoot.get("generated_at").asText(),
                        scoredOn,
                        parsedAggregates.size(),
                        upserted
                );
            } catch (Exception ex) {
                c.rollback();
                if (ex instanceof SQLException sqe) {
                    throw sqe;
                }
                if (ex instanceof RuntimeException re) {
                    throw re;
                }
                throw new IllegalStateException("Demand import failed and was rolled back.", ex);
            } finally {
                c.setAutoCommit(prevAutoCommit);
            }
        }
    }

    private JsonNode parseJson(Path path) throws IOException {
        try {
            return objectMapper.readTree(Files.readString(path));
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed JSON artifact: " + path.getFileName(), ex);
        }
    }

    private void validateSharedMetadata(JsonNode slotRoot, JsonNode catRoot) {
        if (slotRoot == null || !slotRoot.isObject() || catRoot == null || !catRoot.isObject()) {
            throw new IllegalArgumentException("Export JSON root must be an object.");
        }
        if (!slotRoot.path("is_synthetic_model").asBoolean(false)
                || !catRoot.path("is_synthetic_model").asBoolean(false)) {
            throw new IllegalArgumentException("Both artifacts must declare is_synthetic_model=true.");
        }

        String slotVer = requireText(slotRoot, "model_version");
        String catVer = requireText(catRoot, "model_version");
        if (!EXPECTED_MODEL_VERSION.equals(slotVer) || !slotVer.equals(catVer)) {
            throw new IllegalArgumentException("Model version mismatch or unsupported version: " + slotVer + " / " + catVer);
        }

        String slotTs = requireText(slotRoot, "generated_at");
        String catTs = requireText(catRoot, "generated_at");
        if (!slotTs.equals(catTs)) {
            throw new IllegalArgumentException("Artifact generated_at mismatch: " + slotTs + " vs " + catTs);
        }

        JsonNode slotAssump = slotRoot.path("assumptions");
        JsonNode catAssump = catRoot.path("assumptions");
        if (!slotAssump.isObject() || !catAssump.isObject() || !slotAssump.equals(catAssump)) {
            throw new IllegalArgumentException("Artifact assumptions must exist and match across both files.");
        }

        requireText(slotRoot, "aggregation_method");
        if (!slotRoot.path("zones").isArray() || !catRoot.path("predictions").isArray()) {
            throw new IllegalArgumentException("Missing zones or predictions array.");
        }
    }

    private LocalDate parseScoredOn(JsonNode slotRoot) {
        String raw = requireText(slotRoot, "scored_on");
        try {
            return LocalDate.parse(raw);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid scored_on date: " + raw, ex);
        }
    }

    private List<ZoneShiftDemand> parseAndValidateAggregates(JsonNode slotRoot) {
        List<ZoneShiftDemand> out = new ArrayList<>();
        Set<String> seenPairs = new HashSet<>();

        for (JsonNode z : slotRoot.path("zones")) {
            if (!z.hasNonNull("zone_id") || !z.get("zone_id").canConvertToInt()) {
                throw new IllegalArgumentException("Invalid zone_id in export.");
            }
            int zoneId = z.get("zone_id").asInt();
            if (!z.path("vending_allowed").asBoolean(false)) {
                throw new IllegalArgumentException("Restricted zone included in export: " + zoneId);
            }
            JsonNode shifts = z.path("shifts");
            if (!shifts.isArray() || shifts.isEmpty()) {
                throw new IllegalArgumentException("Zone " + zoneId + " has no shift records.");
            }
            for (JsonNode sh : shifts) {
                String shift = requireText(sh, "shift").toUpperCase();
                if (!"MORNING".equals(shift) && !"EVENING".equals(shift)) {
                    throw new IllegalArgumentException("Unsupported shift: " + shift);
                }
                String key = zoneId + ":" + shift;
                if (!seenPairs.add(key)) {
                    throw new IllegalArgumentException("Duplicate aggregate record for " + key);
                }
                if (!sh.hasNonNull("demand_score") || !sh.get("demand_score").isNumber()) {
                    throw new IllegalArgumentException("Invalid demand_score for " + key);
                }
                double rawScore = sh.get("demand_score").asDouble();
                if (!Double.isFinite(rawScore) || rawScore < 0.0 || rawScore > 100.0) {
                    throw new IllegalArgumentException("demand_score out of range [0, 100] for " + key + ": " + rawScore);
                }
                String level = requireText(sh, "demand_level").toUpperCase();
                String expectedLevel = classifyLevel(rawScore);
                if (!expectedLevel.equals(level)) {
                    throw new IllegalArgumentException(
                            "demand_level mismatch for " + key + ": got " + level + ", expected " + expectedLevel);
                }
                BigDecimal bd = BigDecimal.valueOf(rawScore).setScale(2, RoundingMode.HALF_UP);
                out.add(new ZoneShiftDemand(zoneId, shift, bd, level));
            }
        }

        if (out.size() != EXPECTED_ZONE_SHIFT_RECORDS) {
            throw new IllegalArgumentException(
                    "Expected exactly " + EXPECTED_ZONE_SHIFT_RECORDS + " zone/shift records, got " + out.size());
        }
        return out;
    }

    private Map<Integer, DbZoneInfo> loadDbZones(Connection c) throws SQLException {
        Map<Integer, Set<String>> catsByZone = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT zone_id, category FROM zone_allowed_category");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                catsByZone.computeIfAbsent(rs.getInt("zone_id"), k -> new HashSet<>())
                        .add(rs.getString("category"));
            }
        }

        Map<Integer, DbZoneInfo> zones = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT zone_id, name, area_type, vending_allowed FROM zone");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt("zone_id");
                zones.put(id, new DbZoneInfo(
                        id,
                        rs.getString("name"),
                        rs.getString("area_type"),
                        rs.getBoolean("vending_allowed"),
                        catsByZone.getOrDefault(id, Set.of())
                ));
            }
        }
        return zones;
    }

    private void validateAgainstDbZones(JsonNode slotRoot, Map<Integer, DbZoneInfo> dbZones, List<ZoneShiftDemand> aggregates) {
        Set<Integer> permittedDbZones = new HashSet<>();
        for (DbZoneInfo zi : dbZones.values()) {
            if (zi.vendingAllowed()) {
                permittedDbZones.add(zi.zoneId());
            }
        }

        Set<Integer> seenZones = new HashSet<>();
        for (JsonNode z : slotRoot.path("zones")) {
            int zid = z.get("zone_id").asInt();
            DbZoneInfo dbz = dbZones.get(zid);
            if (dbz == null) {
                throw new IllegalArgumentException("Unknown zone_id not found in database: " + zid);
            }
            if (!dbz.vendingAllowed()) {
                throw new IllegalArgumentException("Restricted zone rejected by database check: " + zid);
            }
            String expName = requireText(z, "zone_name");
            String expType = requireText(z, "area_type");
            if (!dbz.name().equals(expName) || !dbz.areaType().equals(expType)) {
                throw new IllegalArgumentException("Zone metadata mismatch for zone " + zid);
            }
            Set<String> jsonCats = new HashSet<>();
            for (JsonNode cat : z.path("allowed_categories")) {
                jsonCats.add(cat.asText());
            }
            if (!jsonCats.equals(dbz.allowedCategories())) {
                throw new IllegalArgumentException("Allowed categories mismatch for zone " + zid);
            }
            seenZones.add(zid);
        }

        if (!seenZones.equals(permittedDbZones)) {
            throw new IllegalArgumentException("Export zones do not match all vending-enabled database zones.");
        }
        for (ZoneShiftDemand agg : aggregates) {
            if (!permittedDbZones.contains(agg.zoneId())) {
                throw new IllegalArgumentException("Aggregate targets non-permitted zone: " + agg.zoneId());
            }
        }
    }

    private int upsertSlotDemandRows(Connection c, List<ZoneShiftDemand> aggregates, LocalDate scoredOn) throws SQLException {
        String slotSql = "SELECT slot_id FROM slot WHERE zone_id = ? ORDER BY slot_id";
        String upsertSql = """
                INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    demand_score = VALUES(demand_score),
                    demand_level = VALUES(demand_level),
                    scored_on    = VALUES(scored_on)
                """;
        int total = 0;
        try (PreparedStatement sel = c.prepareStatement(slotSql);
             PreparedStatement ups = c.prepareStatement(upsertSql)) {
            for (ZoneShiftDemand agg : aggregates) {
                sel.setInt(1, agg.zoneId());
                int zoneSlots = 0;
                try (ResultSet rs = sel.executeQuery()) {
                    while (rs.next()) {
                        int slotId = rs.getInt("slot_id");
                        ups.setInt(1, slotId);
                        ups.setString(2, agg.shift());
                        ups.setBigDecimal(3, agg.score());
                        ups.setString(4, agg.level());
                        ups.setDate(5, Date.valueOf(scoredOn));
                        ups.executeUpdate();
                        zoneSlots++;
                        total++;
                    }
                }
                if (zoneSlots == 0) {
                    throw new IllegalStateException("No slots found in database for permitted zone " + agg.zoneId());
                }
            }
        }
        return total;
    }

    public static String classifyLevel(double score) {
        if (score >= 70.0) return "HIGH";
        if (score >= 40.0) return "MEDIUM";
        return "LOW";
    }

    private static String requireText(JsonNode node, String field) {
        if (!node.hasNonNull(field) || node.get(field).asText().isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + field);
        }
        return node.get(field).asText();
    }
}
