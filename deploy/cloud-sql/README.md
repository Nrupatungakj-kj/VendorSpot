# VendorSpot — Cloud Database Initialization & Recovery Guide

These scripts initialize a **fresh, empty MySQL 8 cloud database** (such as Railway MySQL) without hardcoding any database name (`USE ...`), dropping tables, or inserting demo passwords/users.

## 1. Exact Initialization Order

Run against your explicitly selected target cloud database **in batch mode without `--force`**, stopping immediately on any error:

1. `01_schema.sql` — Base P1 tables (`CREATE TABLE IF NOT EXISTS`, no `DROP TABLE`, no `USE`)
2. `02_migration_001_hybrid_allocation.sql` — Adds `application.preferred_zone_id` FK and creates the `zone_allowed_category` table (zone-category mappings are inserted in `05_seed_bengaluru_demo.sql` after zones exist)
3. `03_migration_002_web_integration.sql` — Adds phone/enabled/nullable-email on `users`, `user_role_assignments`, verification metadata on `vendor_profile`, `vendor_vouches`, `violations`, `complaints`, and zone metadata columns
4. `04_migration_003_permit_verification_token.sql` — Adds `permit.verification_token_hash CHAR(64)`, `permit.token_issued_at DATETIME`, and unique index `uq_permit_token_hash`
5. `05_seed_bengaluru_demo.sql` — Seeds Zones 1–6 (40 slots, Zone 4 `School Gate` restricted), `zone_neighbor`, `zone_allowed_category` (Zones 1–3, 5 & 6), Bengaluru OSM/Wikipedia reference metadata, and `allocation_window` #1 (`OPEN`). **Zero demo users, vendors, applications, permits, or draw logs.**
6. `06_seed_slot_demand_72.sql` — Seeds **72 synthetic demonstration `slot_demand` rows** generated from `ml/artifacts/slot_demand_export.json` (`model_version=rf-synth-v1`, `scored_on=2026-12-23`, Zone 4 excluded). **NOT measured Bengaluru demand.**

> **Note:** After initialization, provision the **single initial `ADMIN` account** once by starting the app with `APP_ADMIN_BOOTSTRAP_ENABLED=true`, `APP_ADMIN_BOOTSTRAP_EMAIL`, and a strong `APP_ADMIN_BOOTSTRAP_PASSWORD`. Immediately after first login, set `APP_ADMIN_BOOTSTRAP_ENABLED=false` and remove `APP_ADMIN_BOOTSTRAP_PASSWORD` from Railway environment variables.

## 2. Expected Counts After Initialization

| Object / Table | Expected Count |
|----------------|----------------|
| Tables | **19** |
| `zone` | **6** (Zone 4 `vending_allowed = 0`, Zones 1/2/3/5/6 `vending_allowed = 1`) |
| `slot` | **40** (`10, 8, 6, 4, 6, 6`) |
| `zone_allowed_category` | **15** |
| `slot_demand` | **72** (`20, 16, 12, 0, 12, 12`) |
| `allocation_window` | **1** (`OPEN`) |
| `users` / `vendor_profile` / `application` / `permit` / `waitlist` / `draw_log` / `audit_log` | **0** |

## 3. Idempotency & Rerun Limitations

- `01_schema.sql`: Safe to inspect/re-run (`CREATE TABLE IF NOT EXISTS`).
- `02_migration_001_hybrid_allocation.sql`, `03_migration_002_web_integration.sql`, `04_migration_003_permit_verification_token.sql`: **Run ONCE** on a fresh database. Re-running `ALTER TABLE ... ADD COLUMN` / `ADD CONSTRAINT` / `ADD UNIQUE KEY` will fail with duplicate column/key errors (expected in MySQL 8 without procedural checks).
- `05_seed_bengaluru_demo.sql`: Uses `WHERE NOT EXISTS` and `INSERT IGNORE` plus preflight validation checks for Zones 5 & 6; safe to re-run when target rows already match expected identities.
- `06_seed_slot_demand_72.sql`: Safe to re-run (`ON DUPLICATE KEY UPDATE`).

## 4. Backup & Recovery Procedure

### Logical backup (`mysqldump`)
Use Railway's public/TCP proxy connection (or internal tunnel) with credentials supplied via secure environment variables (`MYSQL_PWD`), never hardcoded:

```bash
mysqldump -h <DB_HOST> -P <DB_PORT> -u <DB_USER> \
  --single-transaction --routines --triggers --events \
  --set-gtid-purged=OFF <DB_NAME> > vendorspot_backup_$(date +%Y%m%d).sql
```

Store backups privately outside Git (and separately back up **`APP_PERMIT_TOKEN_SECRET`** in your password manager — losing this secret invalidates re-derivation of existing permit QR tokens).

### Restore into a newly created empty database
```bash
mysql -h <NEW_HOST> -P <NEW_PORT> -u <NEW_USER> -D <NEW_DB_NAME> < vendorspot_backup_YYYYMMDD.sql
```

### Recommended backup frequency (college demo)
- Before the demo rehearsal and before the live presentation.
- After any significant batch of vendor registrations/permit approvals if you want to preserve demo state.

### If a Railway volume is lost
1. Provision a fresh MySQL service with a new persistent volume.
2. Restore the latest `mysqldump` file (or re-run scripts `01` → `06` to rebuild the clean Bengaluru demo baseline).
3. Restore the exact same `APP_PERMIT_TOKEN_SECRET` environment variable on the web service so previously downloaded permit PDFs/QR codes remain verifiable.

### Post-restore verification queries
```sql
SELECT 'tables' AS check_name, COUNT(*) AS cnt FROM information_schema.tables WHERE table_schema = DATABASE()
UNION ALL SELECT 'zone', COUNT(*) FROM zone
UNION ALL SELECT 'slot', COUNT(*) FROM slot
UNION ALL SELECT 'slot_demand', COUNT(*) FROM slot_demand
UNION ALL SELECT 'zone_allowed_category', COUNT(*) FROM zone_allowed_category
UNION ALL SELECT 'allocation_window', COUNT(*) FROM allocation_window;

SELECT zone_id, code, name, vending_allowed FROM zone ORDER BY zone_id;
```
