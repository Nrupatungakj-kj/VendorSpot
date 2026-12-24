-- VendorSpot Cloud Deployment | 03_migration_002_web_integration.sql (no USE)
-- =====================================================================
-- VendorSpot | Stage 3B Step 2: Additive Web & Verification Migration
-- Target: Explicitly selected cloud database (no USE statement)
-- Strictly additive: no drops, no renames, no enum overwrites.
-- =====================================================================

-- 1. Users: canonical phone, enabled flag, nullable email for phone-only vendors
ALTER TABLE users
    MODIFY COLUMN email VARCHAR(120) NULL,
    ADD COLUMN phone VARCHAR(20) NULL AFTER email,
    ADD COLUMN enabled TINYINT(1) NOT NULL DEFAULT 1 AFTER role,
    ADD UNIQUE KEY uq_users_phone (phone);

-- Safe, unambiguous phone backfill from vendor_profile (skips duplicates/blanks)
UPDATE users u
JOIN vendor_profile vp ON vp.vendor_id = u.user_id
SET u.phone = TRIM(vp.phone)
WHERE u.phone IS NULL
  AND vp.phone IS NOT NULL
  AND TRIM(vp.phone) <> ''
  AND TRIM(vp.phone) NOT IN (
      SELECT dup_phone FROM (
          SELECT TRIM(phone) AS dup_phone
          FROM vendor_profile
          WHERE phone IS NOT NULL AND TRIM(phone) <> ''
          GROUP BY TRIM(phone)
          HAVING COUNT(*) > 1
      ) AS dups
  );

-- 2. Multi-role staff & authority assignments (preserves P1 users.role ENUM)
CREATE TABLE IF NOT EXISTS user_role_assignments (
    user_id     INT NOT NULL,
    authority   ENUM('VENDOR', 'VOLUNTEER', 'INSPECTOR', 'ADMIN') NOT NULL,
    assigned_by INT NULL,
    assigned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, authority),
    CONSTRAINT fk_ura_user FOREIGN KEY (user_id) REFERENCES users(user_id) ON DELETE CASCADE,
    CONSTRAINT fk_ura_assigned_by FOREIGN KEY (assigned_by) REFERENCES users(user_id) ON DELETE SET NULL
);

-- 3 & 4. Vendor profile registration + verification review metadata
-- Preserves P1 verification ENUM('PENDING','VERIFIED','REJECTED') unchanged.
ALTER TABLE vendor_profile
    ADD COLUMN vendor_code VARCHAR(30) NULL AFTER vendor_id,
    ADD COLUMN id_number VARCHAR(50) NULL AFTER category,
    ADD COLUMN ward VARCHAR(120) NULL AFTER id_number,
    ADD COLUMN landmark VARCHAR(150) NULL AFTER ward,
    ADD COLUMN residential_address VARCHAR(255) NULL AFTER landmark,
    ADD COLUMN latitude DOUBLE NULL AFTER residential_address,
    ADD COLUMN longitude DOUBLE NULL AFTER latitude,
    ADD COLUMN photo_data LONGBLOB NULL AFTER longitude,
    ADD COLUMN photo_content_type VARCHAR(80) NULL AFTER photo_data,
    ADD COLUMN registered_by_user_id INT NULL AFTER verification,
    ADD COLUMN registered_at DATETIME NULL AFTER registered_by_user_id,
    ADD COLUMN review_state ENUM('NEW', 'AUTO_VERIFIED', 'FLAGGED_FOR_REVIEW', 'STAFF_VERIFIED', 'STAFF_REJECTED')
        NOT NULL DEFAULT 'NEW' AFTER registered_at,
    ADD COLUMN risk_flags VARCHAR(255) NULL AFTER review_state,
    ADD COLUMN verified_by_user_id INT NULL AFTER risk_flags,
    ADD COLUMN verified_at DATETIME NULL AFTER verified_by_user_id,
    ADD COLUMN verification_notes VARCHAR(400) NULL AFTER verified_at,
    ADD UNIQUE KEY uq_vendor_code (vendor_code),
    ADD CONSTRAINT fk_vendor_registered_by FOREIGN KEY (registered_by_user_id) REFERENCES users(user_id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_vendor_verified_by FOREIGN KEY (verified_by_user_id) REFERENCES users(user_id) ON DELETE SET NULL;

-- 5. Peer vouching (no self-vouch, one vouch per voucher-target pair)
CREATE TABLE IF NOT EXISTS vendor_vouches (
    vouch_id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    voucher_vendor_id INT NOT NULL,
    target_vendor_id  INT NOT NULL,
    created_at        DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_vouch_pair (voucher_vendor_id, target_vendor_id),
    CONSTRAINT chk_no_self_vouch CHECK (voucher_vendor_id <> target_vendor_id),
    CONSTRAINT fk_vouch_voucher FOREIGN KEY (voucher_vendor_id) REFERENCES vendor_profile(vendor_id) ON DELETE CASCADE,
    CONSTRAINT fk_vouch_target  FOREIGN KEY (target_vendor_id)  REFERENCES vendor_profile(vendor_id) ON DELETE CASCADE
);

-- 6. Zone UI & map metadata
ALTER TABLE zone
    ADD COLUMN code VARCHAR(20) NULL AFTER zone_id,
    ADD COLUMN area VARCHAR(150) NULL AFTER area_type,
    ADD COLUMN address VARCHAR(255) NULL AFTER area,
    ADD COLUMN landmark VARCHAR(150) NULL AFTER address,
    ADD COLUMN latitude DOUBLE NULL AFTER landmark,
    ADD COLUMN longitude DOUBLE NULL AFTER latitude,
    ADD COLUMN description VARCHAR(400) NULL AFTER longitude,
    ADD UNIQUE KEY uq_zone_code (code);

-- 7. Application review & supporting document metadata
ALTER TABLE application
    ADD COLUMN stall_details VARCHAR(500) NULL AFTER reason_text,
    ADD COLUMN document_original_name VARCHAR(255) NULL AFTER stall_details,
    ADD COLUMN document_content_type VARCHAR(100) NULL AFTER document_original_name,
    ADD COLUMN document_data LONGBLOB NULL AFTER document_content_type,
    ADD COLUMN reviewed_at DATETIME NULL AFTER created_at,
    ADD COLUMN reviewed_by_user_id INT NULL AFTER reviewed_at,
    ADD COLUMN admin_remarks VARCHAR(500) NULL AFTER reviewed_by_user_id,
    ADD CONSTRAINT fk_app_reviewed_by FOREIGN KEY (reviewed_by_user_id) REFERENCES users(user_id) ON DELETE SET NULL;

-- 8. Permit certificate & renewal metadata (preserves holds_slot & unique indexes)
ALTER TABLE permit
    ADD COLUMN permit_number VARCHAR(40) NULL AFTER permit_id,
    ADD COLUMN renewal_count INT NOT NULL DEFAULT 0 AFTER app_id,
    ADD COLUMN last_renewed_at DATETIME NULL AFTER renewal_count,
    ADD COLUMN revocation_reason VARCHAR(400) NULL AFTER last_renewed_at,
    ADD UNIQUE KEY uq_permit_number (permit_number);

-- 9. Detailed audit information for manual overrides & verification decisions
ALTER TABLE audit_log
    ADD COLUMN old_detail VARCHAR(150) NULL AFTER new_status,
    ADD COLUMN new_detail VARCHAR(150) NULL AFTER old_detail;

-- 10. Web-owned violations & complaints tables
CREATE TABLE IF NOT EXISTS violations (
    violation_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    vendor_id           INT NOT NULL,
    permit_id           BIGINT NULL,
    inspected_zone_id   INT NULL,
    recorded_by_user_id INT NOT NULL,
    violation_type      VARCHAR(35) NOT NULL,
    fine_amount         DECIMAL(10, 2) NOT NULL,
    fine_status         ENUM('UNPAID', 'PAID', 'WAIVED') NOT NULL DEFAULT 'UNPAID',
    remarks             VARCHAR(500) NOT NULL,
    recorded_at         DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    settled_at          DATETIME NULL,
    CONSTRAINT fk_viol_vendor FOREIGN KEY (vendor_id) REFERENCES vendor_profile(vendor_id) ON DELETE CASCADE,
    CONSTRAINT fk_viol_permit FOREIGN KEY (permit_id) REFERENCES permit(permit_id) ON DELETE SET NULL,
    CONSTRAINT fk_viol_zone   FOREIGN KEY (inspected_zone_id) REFERENCES zone(zone_id) ON DELETE SET NULL,
    CONSTRAINT fk_viol_actor  FOREIGN KEY (recorded_by_user_id) REFERENCES users(user_id)
);

CREATE TABLE IF NOT EXISTS complaints (
    complaint_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    vendor_id           INT NOT NULL,
    type                VARCHAR(20) NOT NULL,
    subject             VARCHAR(150) NOT NULL,
    description         VARCHAR(1000) NOT NULL,
    status              ENUM('OPEN', 'IN_REVIEW', 'RESOLVED', 'DISMISSED') NOT NULL DEFAULT 'OPEN',
    admin_response      VARCHAR(800) NULL,
    resolved_by_user_id INT NULL,
    created_at          DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_comp_vendor   FOREIGN KEY (vendor_id) REFERENCES vendor_profile(vendor_id) ON DELETE CASCADE,
    CONSTRAINT fk_comp_resolver FOREIGN KEY (resolved_by_user_id) REFERENCES users(user_id) ON DELETE SET NULL
);

