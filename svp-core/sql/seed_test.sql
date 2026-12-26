USE svp_test;

-- Admin (P3 will replace the password hash with a real BCrypt hash)
INSERT INTO users (user_id, full_name, email, password_hash, role)
VALUES (1, 'Demo Admin', 'admin@svp.demo', 'CHANGE_ME_BCRYPT', 'ADMIN');

-- Six sample vendors
INSERT INTO users (user_id, full_name, email, password_hash, role) VALUES
 (2, 'Ravi Kumar',    'ravi@svp.demo',    'CHANGE_ME_BCRYPT', 'VENDOR'),
 (3, 'Lakshmi Devi',  'lakshmi@svp.demo', 'CHANGE_ME_BCRYPT', 'VENDOR'),
 (4, 'Imran Khan',    'imran@svp.demo',   'CHANGE_ME_BCRYPT', 'VENDOR'),
 (5, 'Divya Shetty',  'divya@svp.demo',   'CHANGE_ME_BCRYPT', 'VENDOR'),
 (6, 'Suresh Gowda',  'suresh@svp.demo',  'CHANGE_ME_BCRYPT', 'VENDOR'),
 (7, 'Meena Rao',     'meena@svp.demo',   'CHANGE_ME_BCRYPT', 'VENDOR');

INSERT INTO vendor_profile (vendor_id, phone, business_name, category, is_existing_vendor, verification) VALUES
 (2, '9000000002', 'Ravi Fresh Fruits',  'Fruits & vegetables', 1, 'VERIFIED'),
 (3, '9000000003', 'Lakshmi Flowers',    'Flowers',             1, 'VERIFIED'),
 (4, '9000000004', 'Imran Chaat Corner', 'Food & beverages',    0, 'VERIFIED'),
 (5, '9000000005', 'Divya Tea Stall',    'Food & beverages',    0, 'VERIFIED'),
 (6, '9000000006', 'Suresh Garments',    'Clothing',            0, 'PENDING'),
 (7, '9000000007', 'Meena Snacks',       'Food & beverages',    0, 'VERIFIED');

-- Four zones (zone 4 does NOT allow vending: useful for eligibility tests later)
INSERT INTO zone (zone_id, name, area_type, vending_allowed) VALUES
 (1, 'Market Road',   'MARKET',    1),
 (2, 'Bus Stand',     'BUS_STAND', 1),
 (3, 'Lake View Park','PARK',      1),
 (4, 'School Gate',   'SCHOOL',    0);

INSERT INTO slot (zone_id, slot_no) VALUES
 (1,'M-01'),(1,'M-02'),(1,'M-03'),(1,'M-04'),(1,'M-05'),(1,'M-06'),(1,'M-07'),(1,'M-08'),(1,'M-09'),(1,'M-10'),
 (2,'B-01'),(2,'B-02'),(2,'B-03'),(2,'B-04'),(2,'B-05'),(2,'B-06'),(2,'B-07'),(2,'B-08'),
 (3,'P-01'),(3,'P-02'),(3,'P-03'),(3,'P-04'),(3,'P-05'),(3,'P-06'),
 (4,'S-01'),(4,'S-02'),(4,'S-03'),(4,'S-04');

INSERT INTO zone_neighbor (zone_id, neighbor_zone_id) VALUES
 (1,2),(2,1),(1,3),(3,1),(2,3),(3,2);

INSERT INTO allocation_window (window_id, name, status, permit_start, permit_end)
VALUES (1, 'December 2026 allocation window', 'OPEN', '2026-12-15', '2027-06-14');

-- Placeholder demand scores (P4's AI model will overwrite these)
INSERT INTO slot_demand (slot_id, shift, demand_score, demand_level, scored_on)
SELECT s.slot_id, sh.shift,
       CASE s.zone_id WHEN 1 THEN 85 WHEN 2 THEN 55 ELSE 30 END,
       CASE s.zone_id WHEN 1 THEN 'HIGH' WHEN 2 THEN 'MEDIUM' ELSE 'LOW' END,
       CURDATE()
FROM slot s
JOIN (SELECT 'MORNING' AS shift UNION ALL SELECT 'EVENING') sh
WHERE s.zone_id IN (1,2,3);
