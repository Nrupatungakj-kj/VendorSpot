package com.municipality.vendorpermit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Safely reads validated synthetic category-specific demand predictions from
 * {@code ml/artifacts/category_demand_export.json} without modifying database schema.
 *
 * <p>Degrades gracefully to empty results if the artifact is missing or invalid;
 * never exposes local filesystem paths to callers or browser clients.</p>
 */
@Service
@Profile({"mysql-test", "mysql"})
public class CategoryDemandReaderService {

    private static final Logger log = LoggerFactory.getLogger(CategoryDemandReaderService.class);

    public record CategoryDemandEntry(
            int zoneId,
            String shift,
            String category,
            double demandScore,
            String demandLevel
    ) {}

    private final ObjectMapper objectMapper;
    private final Path artifactPath;

    public CategoryDemandReaderService(
            ObjectMapper objectMapper,
            @Value("${app.ai.category-demand-export-path:../ml/artifacts/category_demand_export.json}") String artifactPath) {
        this.objectMapper = objectMapper;
        this.artifactPath = Path.of(artifactPath);
    }

    public Map<String, List<CategoryDemandEntry>> loadAllGroupedByZoneShift() {
        return loadFromPath(artifactPath);
    }

    public Map<String, List<CategoryDemandEntry>> loadFromPath(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return Collections.emptyMap();
        }
        try {
            JsonNode root = objectMapper.readTree(Files.readString(path));
            if (root == null || !root.isObject()) {
                log.warn("Category demand artifact root is not a JSON object.");
                return Collections.emptyMap();
            }
            if (!root.path("is_synthetic_model").asBoolean(false)) {
                log.warn("Category demand artifact missing is_synthetic_model=true.");
                return Collections.emptyMap();
            }
            String version = root.path("model_version").asText("");
            if (!DemandImportService.EXPECTED_MODEL_VERSION.equals(version)) {
                log.warn("Category demand artifact has unsupported model_version: {}", version);
                return Collections.emptyMap();
            }
            JsonNode predictions = root.path("predictions");
            if (!predictions.isArray()) {
                log.warn("Category demand artifact missing predictions array.");
                return Collections.emptyMap();
            }

            Map<String, List<CategoryDemandEntry>> grouped = new LinkedHashMap<>();
            for (JsonNode p : predictions) {
                if (!p.hasNonNull("zone_id") || !p.get("zone_id").canConvertToInt()) {
                    continue;
                }
                int zoneId = p.get("zone_id").asInt();
                if (zoneId == 4) {
                    continue;
                }
                String shift = p.path("shift").asText("").toUpperCase();
                if (!"MORNING".equals(shift) && !"EVENING".equals(shift)) {
                    continue;
                }
                String category = p.path("category").asText("");
                if (category.isBlank()) {
                    continue;
                }
                if (!p.hasNonNull("demand_score") || !p.get("demand_score").isNumber()) {
                    continue;
                }
                double rawScore = p.get("demand_score").asDouble();
                if (!Double.isFinite(rawScore) || rawScore < 0.0 || rawScore > 100.0) {
                    continue;
                }
                double score = BigDecimal.valueOf(rawScore).setScale(2, RoundingMode.HALF_UP).doubleValue();
                String level = p.path("demand_level").asText("").toUpperCase();
                if (!DemandImportService.classifyLevel(score).equals(level)) {
                    continue;
                }
                String key = zoneId + ":" + shift;
                grouped.computeIfAbsent(key, k -> new ArrayList<>())
                        .add(new CategoryDemandEntry(zoneId, shift, category, score, level));
            }
            return grouped;
        } catch (Exception ex) {
            log.warn("Unable to read category demand artifact safely: {}", ex.getMessage());
            return Collections.emptyMap();
        }
    }
}
