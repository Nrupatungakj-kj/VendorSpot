-- VendorSpot Cloud Deployment | 01_schema.sql (non-destructive, no USE/DROP)
-- =====================================================================
-- Street Vendor Spot Permit system  |  P1 database schema  (MySQL 8)
-- WARNING: running this file DROPS and recreates all tables (wipes data).
-- =====================================================================


-- ---------- people ----------
CREATE TABLE IF NOT EXISTS users (
  user_id       INT AUTO_INCREMENT PRIMARY KEY,
  full_name     VARCHAR(90)  NOT NULL,
  email         VARCHAR(120) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,              -- BCrypt hash (P3 fills this in)
  role          ENUM('VENDOR','ADMIN') NOT NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS vendor_profile (
  vendor_id          INT PRIMARY KEY,
  phone              VARCHAR(20),
  business_name      VARCHAR(100),
  category           VARCHAR(40),
  is_existing_vendor TINYINT(1) NOT NULL DEFAULT 0,  -- 1 = was surveyed/registered earlier (draw group 1)
  verification       ENUM('PENDING','VERIFIED','REJECTED') NOT NULL DEFAULT 'PENDING',
  FOREIGN KEY (vendor_id) REFERENCES users(user_id) ON DELETE CASCADE
);

-- ---------- places ----------
CREATE TABLE IF NOT EXISTS zone (
  zone_id         INT AUTO_INCREMENT PRIMARY KEY,
  name            VARCHAR(80) NOT NULL,
  area_type       ENUM('MARKET','BUS_STAND','SCHOOL','PARK','RESIDENTIAL') NOT NULL,
  vending_allowed TINYINT(1) NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS slot (
  slot_id INT AUTO_INCREMENT PRIMARY KEY,
  zone_id INT NOT NULL,
  slot_no VARCHAR(10) NOT NULL,
  UNIQUE (zone_id, slot_no),
  FOREIGN KEY (zone_id) REFERENCES zone(zone_id)
);

CREATE TABLE IF NOT EXISTS zone_neighbor (                        -- "adjoining zones" (used for suggestions)
  zone_id          INT NOT NULL,
  neighbor_zone_id INT NOT NULL,
  PRIMARY KEY (zone_id, neighbor_zone_id),
  FOREIGN KEY (zone_id)          REFERENCES zone(zone_id),
  FOREIGN KEY (neighbor_zone_id) REFERENCES zone(zone_id)
);

-- ---------- allocation ----------
CREATE TABLE IF NOT EXISTS allocation_window (
  window_id    INT AUTO_INCREMENT PRIMARY KEY,
  name         VARCHAR(80) NOT NULL,
  status       ENUM('OPEN','CLOSED','DRAWN') NOT NULL DEFAULT 'OPEN',
  permit_start DATE NOT NULL,                       -- term of the permits created by this window
  permit_end   DATE NOT NULL
);

CREATE TABLE IF NOT EXISTS application (
  app_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  vendor_id   INT NOT NULL,
  window_id   INT NOT NULL,
  status      ENUM('SUBMITTED','INELIGIBLE','WAITLISTED','SELECTED','APPROVED','REJECTED','WITHDRAWN')
              NOT NULL DEFAULT 'SUBMITTED',
  reason_code VARCHAR(60),
  reason_text VARCHAR(255),
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (vendor_id, window_id),                    -- one application per vendor per window
  FOREIGN KEY (vendor_id) REFERENCES users(user_id) ON DELETE CASCADE,
  FOREIGN KEY (window_id) REFERENCES allocation_window(window_id)
);

CREATE TABLE IF NOT EXISTS application_choice (
  app_id  BIGINT NOT NULL,
  rank_no TINYINT NOT NULL,                         -- 1 = most preferred
  slot_id INT NOT NULL,
  shift   ENUM('MORNING','EVENING') NOT NULL,
  PRIMARY KEY (app_id, rank_no),
  FOREIGN KEY (app_id)  REFERENCES application(app_id) ON DELETE CASCADE,
  FOREIGN KEY (slot_id) REFERENCES slot(slot_id)
);

CREATE TABLE IF NOT EXISTS waitlist (
  wait_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  app_id    BIGINT NOT NULL UNIQUE,
  window_id INT NOT NULL,
  zone_id   INT NOT NULL,                           -- zone of the vendor's first choice
  shift     ENUM('MORNING','EVENING') NOT NULL,     -- shift of the vendor's first choice
  position  INT NOT NULL,                           -- order in the line (lower = sooner)
  status    ENUM('WAITING','PROMOTED','REMOVED') NOT NULL DEFAULT 'WAITING',
  FOREIGN KEY (app_id) REFERENCES application(app_id) ON DELETE CASCADE
);

-- ---------- permits (THE KEY RULE) ----------
CREATE TABLE IF NOT EXISTS permit (
  permit_id  BIGINT AUTO_INCREMENT PRIMARY KEY,
  vendor_id  INT NOT NULL,
  slot_id    INT NOT NULL,
  shift      ENUM('MORNING','EVENING') NOT NULL,
  start_date DATE NOT NULL,
  end_date   DATE NOT NULL,
  status     ENUM('RESERVED','ACTIVE','EXPIRED','REVOKED','CANCELLED') NOT NULL,
  app_id     BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  -- holds_slot is 1 only while the permit is RESERVED or ACTIVE, otherwise NULL.
  -- A UNIQUE index allows many NULLs but only one "1", so the DATABASE itself
  -- refuses a second holder for the same slot + shift, even if two requests
  -- arrive at the same instant.
  holds_slot TINYINT GENERATED ALWAYS AS (IF(status IN ('RESERVED','ACTIVE'), 1, NULL)) STORED,
  UNIQUE KEY uq_slot_once   (slot_id, shift, holds_slot),
  UNIQUE KEY uq_vendor_once (vendor_id, holds_slot),
  FOREIGN KEY (vendor_id) REFERENCES users(user_id) ON DELETE CASCADE,
  FOREIGN KEY (slot_id)   REFERENCES slot(slot_id),
  FOREIGN KEY (app_id)    REFERENCES application(app_id) ON DELETE SET NULL
);

-- ---------- history & AI ----------
CREATE TABLE IF NOT EXISTS audit_log (                            -- append only: never UPDATE or DELETE rows
  log_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  entity_type VARCHAR(30) NOT NULL,
  entity_id   BIGINT NOT NULL,
  old_status  VARCHAR(30),
  new_status  VARCHAR(30),
  actor_id    INT NULL,                             -- NULL = system
  reason      VARCHAR(255),
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS draw_log (                             -- lets anyone replay a draw
  draw_id    BIGINT AUTO_INCREMENT PRIMARY KEY,
  window_id  INT NOT NULL,
  seed       BIGINT NOT NULL,
  order_csv  TEXT NOT NULL,                         -- application ids in draw order
  run_by     INT NULL,
  run_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS slot_demand (                          -- filled by P4's AI model
  slot_id      INT NOT NULL,
  shift        ENUM('MORNING','EVENING') NOT NULL,
  demand_score DECIMAL(5,2) NOT NULL,
  demand_level ENUM('LOW','MEDIUM','HIGH') NOT NULL,
  scored_on    DATE NOT NULL,
  PRIMARY KEY (slot_id, shift),
  FOREIGN KEY (slot_id) REFERENCES slot(slot_id)
);

-- ---------- TEST ONLY ----------
-- A deliberately UNSAFE copy of the permit table (no unique rule) used by
-- ConcurrencyDemo to show what happens with a plain "check, then insert".
CREATE TABLE IF NOT EXISTS permit_naive (
  id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  vendor_id INT NOT NULL,
  slot_id   INT NOT NULL,
  shift     ENUM('MORNING','EVENING') NOT NULL
);

