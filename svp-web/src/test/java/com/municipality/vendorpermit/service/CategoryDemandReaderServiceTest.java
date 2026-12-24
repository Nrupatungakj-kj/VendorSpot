package com.municipality.vendorpermit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryDemandReaderServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void returnsEmptyMapWhenArtifactMissing(@TempDir Path tempDir) {
        CategoryDemandReaderService svc = new CategoryDemandReaderService(
                objectMapper, tempDir.resolve("missing.json").toString());
        assertThat(svc.loadAllGroupedByZoneShift()).isEmpty();
    }

    @Test
    void returnsEmptyMapWhenArtifactInvalidOrWrongVersion(@TempDir Path tempDir) throws Exception {
        Path badJson = tempDir.resolve("bad.json");
        Files.writeString(badJson, "{not valid json");
        CategoryDemandReaderService svc = new CategoryDemandReaderService(objectMapper, badJson.toString());
        assertThat(svc.loadAllGroupedByZoneShift()).isEmpty();

        Path notSynthetic = tempDir.resolve("non_synthetic.json");
        Files.writeString(notSynthetic, """
                {"is_synthetic_model": false, "model_version": "rf-synth-v1", "predictions": []}
                """);
        assertThat(svc.loadFromPath(notSynthetic)).isEmpty();

        Path wrongVersion = tempDir.resolve("wrong_version.json");
        Files.writeString(wrongVersion, """
                {"is_synthetic_model": true, "model_version": "other-v99", "predictions": []}
                """);
        assertThat(svc.loadFromPath(wrongVersion)).isEmpty();
    }

    @Test
    void filtersOutRestrictedZoneAndInconsistentLevels(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("valid.json");
        Files.writeString(file, """
                {
                  "is_synthetic_model": true,
                  "model_version": "rf-synth-v1",
                  "predictions": [
                    {"zone_id": 2, "shift": "EVENING", "category": "Food & beverages", "demand_score": 73.13, "demand_level": "HIGH"},
                    {"zone_id": 4, "shift": "MORNING", "category": "Food & beverages", "demand_score": 50.00, "demand_level": "MEDIUM"},
                    {"zone_id": 1, "shift": "MORNING", "category": "Textiles", "demand_score": 80.00, "demand_level": "LOW"}
                  ]
                }
                """);
        CategoryDemandReaderService svc = new CategoryDemandReaderService(objectMapper, file.toString());
        var result = svc.loadAllGroupedByZoneShift();
        assertThat(result).containsOnlyKeys("2:EVENING");
        assertThat(result.get("2:EVENING")).hasSize(1);
        assertThat(result.get("2:EVENING").get(0).demandScore()).isEqualTo(73.13);
        assertThat(result.get("2:EVENING").get(0).demandLevel()).isEqualTo("HIGH");
    }
}
