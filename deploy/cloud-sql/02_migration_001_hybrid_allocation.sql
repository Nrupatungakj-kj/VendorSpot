-- VendorSpot Cloud Deployment | 02_migration_001_hybrid_allocation.sql (no USE)

-- 1. Store the vendor's explicitly preferred zone.
ALTER TABLE application
ADD COLUMN preferred_zone_id INT NULL AFTER window_id,
ADD CONSTRAINT fk_application_preferred_zone
    FOREIGN KEY (preferred_zone_id)
    REFERENCES zone(zone_id);

-- 2. Define which vendor categories are permitted in each zone.
CREATE TABLE IF NOT EXISTS zone_allowed_category (
    zone_id INT NOT NULL,
    category VARCHAR(40) NOT NULL,

    PRIMARY KEY (zone_id, category),

    CONSTRAINT fk_zone_category_zone
        FOREIGN KEY (zone_id)
        REFERENCES zone(zone_id)
        ON DELETE CASCADE
);

-- Note: Seed INSERTs for zone_allowed_category (Zones 1-3) were moved to
-- 05_seed_bengaluru_demo.sql so scripts 01-04 remain pure DDL.
