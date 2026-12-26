-- =====================================================================
-- VendorSpot Cloud Deployment | 05_seed_bengaluru_demo.sql
-- Inserts Bengaluru demonstration zones (1-6), 40 slots, neighbors,
-- allowed categories, and 1 OPEN allocation window.
-- ZERO demo users, vendors, applications, permits, or draw records.
-- Zone 4 (School Gate) remains restricted (vending_allowed = 0).
-- =====================================================================

INSERT INTO zone (zone_id, name, area_type, vending_allowed)
SELECT 1, 'Market Road', 'MARKET', 1 WHERE NOT EXISTS (SELECT 1 FROM zone WHERE zone_id = 1);
INSERT INTO zone (zone_id, name, area_type, vending_allowed)
SELECT 2, 'Bus Stand', 'BUS_STAND', 1 WHERE NOT EXISTS (SELECT 1 FROM zone WHERE zone_id = 2);
INSERT INTO zone (zone_id, name, area_type, vending_allowed)
SELECT 3, 'Lake View Park', 'PARK', 1 WHERE NOT EXISTS (SELECT 1 FROM zone WHERE zone_id = 3);
INSERT INTO zone (zone_id, name, area_type, vending_allowed)
SELECT 4, 'School Gate', 'SCHOOL', 0 WHERE NOT EXISTS (SELECT 1 FROM zone WHERE zone_id = 4);

INSERT IGNORE INTO slot (zone_id, slot_no) VALUES
 (1,'M-01'),(1,'M-02'),(1,'M-03'),(1,'M-04'),(1,'M-05'),(1,'M-06'),(1,'M-07'),(1,'M-08'),(1,'M-09'),(1,'M-10'),
 (2,'B-01'),(2,'B-02'),(2,'B-03'),(2,'B-04'),(2,'B-05'),(2,'B-06'),(2,'B-07'),(2,'B-08'),
 (3,'P-01'),(3,'P-02'),(3,'P-03'),(3,'P-04'),(3,'P-05'),(3,'P-06'),
 (4,'S-01'),(4,'S-02'),(4,'S-03'),(4,'S-04');

INSERT IGNORE INTO zone_neighbor (zone_id, neighbor_zone_id) VALUES
 (1,2),(2,1),(1,3),(3,1),(2,3),(3,2);

-- Allowed categories for Zones 1-3 (moved from 02_migration_001_hybrid_allocation.sql;
-- PRIMARY KEY (zone_id, category) prevents duplicates)
INSERT IGNORE INTO zone_allowed_category (zone_id, category) VALUES
 (1, 'Fruits & vegetables'),
 (1, 'Flowers'),
 (1, 'Food & beverages'),
 (1, 'Clothing'),
 (2, 'Food & beverages'),
 (2, 'Fruits & vegetables'),
 (3, 'Flowers'),
 (3, 'Food & beverages');

INSERT INTO allocation_window (window_id, name, status, permit_start, permit_end)
SELECT 1, 'December 2026 allocation window', 'OPEN', '2026-12-15', '2027-06-14'
WHERE NOT EXISTS (SELECT 1 FROM allocation_window WHERE window_id = 1);

-- =====================================================================
-- Targets the explicitly selected cloud database (no USE statement).
-- =====================================================================
-- PURPOSE:
--   Enriches existing P1 zones (1-3) with real-world Bengaluru geographic
--   reference coordinates/landmarks where metadata is NULL, and adds two
--   demonstration-only microzones (5: Jayanagar 4th Block, 6: Gandhi Bazaar)
--   with simulated slot grids (J-01..J-06, G-01..G-06).
--
-- REAL REFERENCE DATA vs. SIMULATED DEMONSTRATION DATA:
--   - REAL: Locality names, street/landmark context, and WGS84 coordinates
--     sourced from OpenStreetMap & Wikipedia (approx. locality/landmark centers;
--     exact BBMP Town Vending Committee polygon boundaries are not publicly
--     available in open datasets).
--   - SIMULATED: Microzone codes, zone descriptions, individual slot numbers,
--     and category mappings for demonstration only. These are NOT official
--     BBMP-approved vending zones.
--
-- SAFETY & IDEMPOTENCE:
-- Targets the explicitly selected cloud database (no USE statement).
--   - Never modifies zone_id, zone.name, area_type, vending_allowed, or
--     existing slot, permit, application, or category records.
--   - Only populates NULL metadata fields on zones 1-3 (zone 4 left NULL).
--   - Uses WHERE NOT EXISTS (avoids ON DUPLICATE KEY UPDATE and broad INSERT IGNORE).
-- =====================================================================


START TRANSACTION;

-- ---------------------------------------------------------------------
-- 0. Preflight validation (aborts before any writes if any check fails)
--    Triggers ERROR 1242 (Subquery returns more than 1 row) if:
--      - zone_id 5 exists without code='BLR-JYN', name='Jayanagar 4th Block',
--        area_type='MARKET', and vending_allowed=1
--      - zone_id 6 exists without code='BLR-GNB', name='Gandhi Bazaar',
--        area_type='MARKET', and vending_allowed=1
--      - BLR-JYN belongs to any zone_id <> 5
--      - BLR-GNB belongs to any zone_id <> 6
--      - BLR-KRM, BLR-MAJ, or BLR-BSV belong to any other zone_id
--    SAFE EXECUTION: Run in batch mode WITHOUT --force so mysql stops
--    immediately on ERROR 1242. If run interactively, execute ROLLBACK;
--    immediately on any error before closing or continuing.
-- ---------------------------------------------------------------------
SELECT (
    SELECT 1 FROM zone
    WHERE (zone_id = 5 AND (COALESCE(code, '') <> 'BLR-JYN' OR name <> 'Jayanagar 4th Block' OR area_type <> 'MARKET' OR vending_allowed <> 1))
       OR (zone_id = 6 AND (COALESCE(code, '') <> 'BLR-GNB' OR name <> 'Gandhi Bazaar' OR area_type <> 'MARKET' OR vending_allowed <> 1))
       OR (code = 'BLR-JYN' AND zone_id <> 5)
       OR (code = 'BLR-GNB' AND zone_id <> 6)
       OR (code = 'BLR-KRM' AND zone_id <> 1)
       OR (code = 'BLR-MAJ' AND zone_id <> 2)
       OR (code = 'BLR-BSV' AND zone_id <> 3)
    UNION ALL
    SELECT 1 FROM zone
    WHERE (zone_id = 5 AND (COALESCE(code, '') <> 'BLR-JYN' OR name <> 'Jayanagar 4th Block' OR area_type <> 'MARKET' OR vending_allowed <> 1))
       OR (zone_id = 6 AND (COALESCE(code, '') <> 'BLR-GNB' OR name <> 'Gandhi Bazaar' OR area_type <> 'MARKET' OR vending_allowed <> 1))
       OR (code = 'BLR-JYN' AND zone_id <> 5)
       OR (code = 'BLR-GNB' AND zone_id <> 6)
       OR (code = 'BLR-KRM' AND zone_id <> 1)
       OR (code = 'BLR-MAJ' AND zone_id <> 2)
       OR (code = 'BLR-BSV' AND zone_id <> 3)
) AS preflight_zone_identity_check;

-- ---------------------------------------------------------------------
-- 1. Enrich existing P1 zones 1-4 (NULL metadata fields only)
-- ---------------------------------------------------------------------
-- Zone 1: Market Road -> KR Market (Krishna Rajendra Market)
-- Source: OpenStreetMap Way 23494413 / Wikipedia (12.96571, 77.57627)
UPDATE zone
SET code        = COALESCE(code, 'BLR-KRM'),
    area        = COALESCE(area, 'KR Market, Avenue Road'),
    address     = COALESCE(address, 'Krishna Rajendra Market Perimeter, Avenue Road, Bengaluru 560002'),
    landmark    = COALESCE(landmark, 'KR Market Main Building & Flower Market'),
    latitude    = COALESCE(latitude, 12.965710),
    longitude   = COALESCE(longitude, 77.576270),
    description = COALESCE(description, 'Simulated demonstration microzone anchored to real OSM/Wikipedia coordinates for KR Market (not an official BBMP vending boundary).')
WHERE zone_id = 1;

-- Zone 2: Bus Stand -> Majestic (Kempegowda Bus Station)
-- Source: Wikipedia / OpenStreetMap (12.97679, 77.57260; ~150m locality variance)
UPDATE zone
SET code        = COALESCE(code, 'BLR-MAJ'),
    area        = COALESCE(area, 'Majestic, Subhash Nagar'),
    address     = COALESCE(address, 'Kempegowda Bus Station Outer Concourse, Dhanvantri Road, Bengaluru 560009'),
    landmark    = COALESCE(landmark, 'Kempegowda Bus Station (KBS) / Majestic Metro'),
    latitude    = COALESCE(latitude, 12.976790),
    longitude   = COALESCE(longitude, 77.572600),
    description = COALESCE(description, 'Simulated demonstration microzone anchored to real OSM/Wikipedia coordinates for Majestic KBS (not an official BBMP vending boundary).')
WHERE zone_id = 2;

-- Zone 3: Lake View Park -> Basavanagudi (Bugle Rock Park / Bull Temple Rd)
-- Source: Wikipedia / OpenStreetMap (12.94290, 77.56820)
UPDATE zone
SET code        = COALESCE(code, 'BLR-BSV'),
    area        = COALESCE(area, 'Basavanagudi, Bull Temple Road'),
    address     = COALESCE(address, 'Bugle Rock Park Perimeter, Bull Temple Road, Basavanagudi, Bengaluru 560004'),
    landmark    = COALESCE(landmark, 'Bugle Rock Park & Dodda Basavana Gudi'),
    latitude    = COALESCE(latitude, 12.942900),
    longitude   = COALESCE(longitude, 77.568200),
    description = COALESCE(description, 'Simulated demonstration microzone anchored to real OSM/Wikipedia coordinates for Basavanagudi Bugle Rock (not an official BBMP vending boundary).')
WHERE zone_id = 3;

-- Zone 4: School Gate (vending_allowed = 0 preserved for P1 eligibility tests)
-- No verified geographic reference point is assigned; all geographic fields remain NULL.

-- ---------------------------------------------------------------------
-- 2. Add demonstration-only zones 5 & 6 (PK existence check; fails loudly
--    on uq_zone_code conflict with another zone_id, never updates unrelated rows)
-- ---------------------------------------------------------------------
-- Zone 5: Jayanagar 4th Block Shopping Complex / TTMC
-- Source: OpenStreetMap / Mapcarta / Wikipedia (12.93045, 77.58390)
INSERT INTO zone (
    zone_id, code, name, area_type, area, address, landmark,
    latitude, longitude, vending_allowed, description
)
SELECT
    5, 'BLR-JYN', 'Jayanagar 4th Block', 'MARKET',
    'Jayanagar 4th Block, 11th Main Road',
    'Jayanagar 4th Block Shopping Complex & TTMC Promenade, Bengaluru 560011',
    'Jayanagar 4th Block Shopping Complex',
    12.930450, 77.583900, 1,
    'Simulated demonstration microzone anchored to real OSM/Wikipedia coordinates for Jayanagar 4th Block (not an official BBMP vending boundary).'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM zone existing WHERE existing.zone_id = 5);

-- Zone 6: Gandhi Bazaar Main Road, Basavanagudi
-- Source: OpenStreetMap Node 10293686956 / Wikipedia (12.94580, 77.57070)
INSERT INTO zone (
    zone_id, code, name, area_type, area, address, landmark,
    latitude, longitude, vending_allowed, description
)
SELECT
    6, 'BLR-GNB', 'Gandhi Bazaar', 'MARKET',
    'Gandhi Bazaar Main Road, Basavanagudi',
    'Gandhi Bazaar Main Road Market Stretch, Basavanagudi, Bengaluru 560004',
    'Gandhi Bazaar Flower & Produce Stretch',
    12.945800, 77.570700, 1,
    'Simulated demonstration microzone anchored to real OSM Node 10293686956 for Gandhi Bazaar (not an official BBMP vending boundary).'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM zone existing WHERE existing.zone_id = 6);

-- ---------------------------------------------------------------------
-- 3. Add simulated slots for zones 5 & 6 (idempotent via NOT EXISTS)
-- ---------------------------------------------------------------------
INSERT INTO slot (zone_id, slot_no)
SELECT 5, s.slot_no
FROM (
    SELECT 'J-01' AS slot_no UNION ALL SELECT 'J-02' UNION ALL SELECT 'J-03'
    UNION ALL SELECT 'J-04' UNION ALL SELECT 'J-05' UNION ALL SELECT 'J-06'
) s
WHERE NOT EXISTS (
    SELECT 1 FROM slot existing WHERE existing.zone_id = 5 AND existing.slot_no = s.slot_no
);

INSERT INTO slot (zone_id, slot_no)
SELECT 6, s.slot_no
FROM (
    SELECT 'G-01' AS slot_no UNION ALL SELECT 'G-02' UNION ALL SELECT 'G-03'
    UNION ALL SELECT 'G-04' UNION ALL SELECT 'G-05' UNION ALL SELECT 'G-06'
) s
WHERE NOT EXISTS (
    SELECT 1 FROM slot existing WHERE existing.zone_id = 6 AND existing.slot_no = s.slot_no
);

-- ---------------------------------------------------------------------
-- 4. Add allowed categories for zones 5 & 6 (uses P1 category strings)
-- ---------------------------------------------------------------------
INSERT INTO zone_allowed_category (zone_id, category)
SELECT zc.zone_id, zc.category
FROM (
    SELECT 5 AS zone_id, 'Fruits & vegetables' AS category
    UNION ALL SELECT 5, 'Flowers'
    UNION ALL SELECT 5, 'Food & beverages'
    UNION ALL SELECT 5, 'Clothing'
    UNION ALL SELECT 6, 'Flowers'
    UNION ALL SELECT 6, 'Fruits & vegetables'
    UNION ALL SELECT 6, 'Food & beverages'
) zc
WHERE NOT EXISTS (
    SELECT 1 FROM zone_allowed_category existing
    WHERE existing.zone_id = zc.zone_id AND existing.category = zc.category
);

COMMIT;

-- =====================================================================
-- 5. READ-ONLY VALIDATION QUERIES (for manual inspection only)
-- =====================================================================
-- 5a. Zone records and geographic metadata
SELECT zone_id, code, name, area_type, vending_allowed, area, landmark, latitude, longitude
FROM zone
ORDER BY zone_id;

-- 5b. Slot counts per zone (2 shifts per slot = total shift-spots)
SELECT z.zone_id, z.code, z.name, COUNT(s.slot_id) AS slot_count, COUNT(s.slot_id) * 2 AS shift_spot_capacity
FROM zone z
LEFT JOIN slot s ON s.zone_id = z.zone_id
GROUP BY z.zone_id, z.code, z.name
ORDER BY z.zone_id;

-- 5c. Category mappings per zone
SELECT z.zone_id, z.name, zac.category
FROM zone z
LEFT JOIN zone_allowed_category zac ON zac.zone_id = z.zone_id
ORDER BY z.zone_id, zac.category;

-- 5d. Existing permit occupancy (holds_slot = 1)
SELECT z.zone_id, z.name, p.shift, COUNT(p.permit_id) AS occupied_count
FROM zone z
LEFT JOIN slot s ON s.zone_id = z.zone_id
LEFT JOIN permit p ON p.slot_id = s.slot_id AND p.holds_slot = 1
GROUP BY z.zone_id, z.name, p.shift
ORDER BY z.zone_id, p.shift;

-- 5e. Shift-specific slot availability (MORNING and EVENING)
SELECT z.zone_id, z.name, s.slot_id, s.slot_no, sh.shift,
       CASE WHEN EXISTS (
           SELECT 1 FROM permit p
           WHERE p.slot_id = s.slot_id AND p.shift = sh.shift AND p.holds_slot = 1
       ) THEN 'OCCUPIED' ELSE 'AVAILABLE' END AS availability
FROM zone z
JOIN slot s ON s.zone_id = z.zone_id
JOIN (SELECT 'MORNING' AS shift UNION ALL SELECT 'EVENING') sh
ORDER BY z.zone_id, s.slot_no, sh.shift;

