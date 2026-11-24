
USE svp_test;

-- 1. Store the vendor's explicitly preferred zone.
ALTER TABLE application
ADD COLUMN preferred_zone_id INT NULL AFTER window_id,
ADD CONSTRAINT fk_application_preferred_zone
    FOREIGN KEY (preferred_zone_id)
    REFERENCES zone(zone_id);

-- 2. Define which vendor categories are permitted in each zone.
CREATE TABLE zone_allowed_category (
    zone_id INT NOT NULL,
    category VARCHAR(40) NOT NULL,

    PRIMARY KEY (zone_id, category),

    CONSTRAINT fk_zone_category_zone
        FOREIGN KEY (zone_id)
        REFERENCES zone(zone_id)
        ON DELETE CASCADE
);
-- 3. Insert permitted vendor categories for each zone.
INSERT INTO zone_allowed_category (zone_id, category) VALUES
(1, 'Fruits & vegetables'),
(1, 'Flowers'),
(1, 'Food & beverages'),
(1, 'Clothing'),
(2, 'Food & beverages'),
(2, 'Fruits & vegetables'),
(3, 'Flowers'),
(3, 'Food & beverages');
