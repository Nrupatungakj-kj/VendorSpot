-- =====================================================================
-- VendorSpot | Migration 003: Permit Verification Token Columns
-- =====================================================================
-- Additive migration for permit verification token columns and unique index.
-- Execute against the target database explicitly (no USE statement here).
-- Ensure the permit table already exists before running.
-- =====================================================================

ALTER TABLE permit
    ADD COLUMN verification_token_hash CHAR(64) NULL AFTER permit_number,
    ADD COLUMN token_issued_at DATETIME NULL AFTER verification_token_hash,
    ADD UNIQUE KEY uq_permit_token_hash (verification_token_hash);

