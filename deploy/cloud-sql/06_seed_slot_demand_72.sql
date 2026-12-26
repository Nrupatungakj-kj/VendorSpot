-- =====================================================================
-- VendorSpot Cloud Deployment | 06_seed_slot_demand_72.sql
-- SYNTHETIC DEMONSTRATION DATA ONLY (NOT measured Bengaluru demand).
-- Source: ml/artifacts/slot_demand_export.json
-- model_version: rf-synth-v1 | generated_at: 2026-12-23T20:46:41Z | scored_on: 2026-12-23
-- Expected result: 72 rows across Zones 1, 2, 3, 5, 6 (Zone 4 excluded).
-- =====================================================================
START TRANSACTION;
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'MORNING', 57.79, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 1
ON DUPLICATE KEY UPDATE demand_score = 57.79, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'EVENING', 61.30, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 1
ON DUPLICATE KEY UPDATE demand_score = 61.30, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'MORNING', 59.61, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 2
ON DUPLICATE KEY UPDATE demand_score = 59.61, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'EVENING', 61.75, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 2
ON DUPLICATE KEY UPDATE demand_score = 61.75, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'MORNING', 51.70, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 3
ON DUPLICATE KEY UPDATE demand_score = 51.70, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'EVENING', 55.54, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 3
ON DUPLICATE KEY UPDATE demand_score = 55.54, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'MORNING', 57.77, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 5
ON DUPLICATE KEY UPDATE demand_score = 57.77, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'EVENING', 59.78, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 5
ON DUPLICATE KEY UPDATE demand_score = 59.78, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'MORNING', 58.51, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 6
ON DUPLICATE KEY UPDATE demand_score = 58.51, demand_level = 'MEDIUM', scored_on = '2026-12-23';
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, 'EVENING', 58.75, 'MEDIUM', '2026-12-23' FROM slot s WHERE s.zone_id = 6
ON DUPLICATE KEY UPDATE demand_score = 58.75, demand_level = 'MEDIUM', scored_on = '2026-12-23';
COMMIT;
