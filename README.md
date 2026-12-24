# VendorSpot — Street Vendor Spot Permit & Micro-Zone Allocation System

VendorSpot is a full-stack municipal street vendor permit and micro-zone allocation platform built with **Java 17**, **Spring Boot 3.3.5**, **MySQL 8 / 9**, **Thymeleaf**, **Leaflet**, **PWA support**, and an advisory **Python / scikit-learn** demand-estimation pipeline.

It digitizes vendor registration, risk-based verification, fair spot allocation, waiting lists, digital permit PDFs, QR-code verification, and multilingual vendor access (**English**, **Kannada**, and **Hindi**).

> **Demo & Synthetic Data Notice:** The Bengaluru micro-zone seed (`BLR-KRM`, `BLR-MAJ`, `BLR-BSV`, `Z-4`, `BLR-JYN`, `BLR-GNB`) and the AI/ML demand estimates (`rf-synth-v1`) are **simulated demonstration data**, not official municipal records or measured footfall/sales data.

---

## Table of Contents

1. [Problem Statement & Overview](#1-problem-statement--overview)
2. [Main Features & User Roles](#2-main-features--user-roles)
3. [System Architecture](#3-system-architecture)
4. [Technology Stack](#4-technology-stack)
5. [Authentication & Role-Based Access Control](#5-authentication--role-based-access-control)
6. [Vendor Registration & Verification Workflow](#6-vendor-registration--verification-workflow)
7. [Application, P1 Allocation Draw, Waitlist & Approval](#7-application-p1-allocation-draw-waitlist--approval)
8. [Digital Permits, PDF Certificates & QR Verification](#8-digital-permits-pdf-certificates--qr-verification)
9. [AI / ML Demand Prediction & Opportunity Scoring](#9-ai--ml-demand-prediction--opportunity-scoring)
10. [Database Structure & Isolation Strategy](#10-database-structure--isolation-strategy)
11. [Prerequisites & Local Setup](#11-prerequisites--local-setup)
12. [Environment Variables](#12-environment-variables)
13. [Running the Application & Tests](#13-running-the-application--tests)
14. [Docker & Railway Deployment Architecture](#14-docker--railway-deployment-architecture)
15. [Current Limitations & Future Improvements](#15-current-limitations--future-improvements)
16. [Documentation Index](#16-documentation-index)

---

## 1. Problem Statement & Overview

Municipal street-vending allocation frequently struggles with opaque spot assignments, duplicate slot occupancy, paper-based permits that are hard to verify in the field, and language barriers for vendors.

VendorSpot addresses these challenges through:
- **Database-enforced exclusivity** preventing two vendors from occupying the same `(slot, shift)` or one vendor from holding multiple active/reserved permits simultaneously.
- **Deterministic hybrid allocation** combining a transparent 100-point suitability score with seeded random tie-breaking so any draw can be reproduced and audited.
- **Tamper-resistant QR verification** backed by HMAC-derived, SHA-256-hashed per-permit tokens.
- **Multilingual, installable PWA UI** supporting English (`en`), Kannada (`kn`), and Hindi (`hi`).
- **Advisory market insights** separating synthetic demand potential, live vendor competition, and live opportunity scoring.

---

## 2. Main Features & User Roles

| Role | Core Capabilities |
|---|---|
| **Public (Unauthenticated)** | Home portal (`/`), micro-zone directory (`/zones`), interactive Leaflet Bengaluru map with slot/shift availability and synthetic AI insights (`/zones/map`), 5-step vendor registration (`/register`), permit QR verification (`/verify/p/{token}`), health endpoint (`/health`), offline fallback (`/offline`). |
| **`VENDOR`** | Dashboard (`/vendor/dashboard`), peer vouching for fellow vendors, permit application with ranked slot/shift preferences (`/vendor/apply`), application history (`/vendor/applications`), active digital permit view (`/vendor/permit`), PDF certificate download (`/permits/certificate/{vendorCode}`), complaints/appeals (`/vendor/complaints`), violations view (`/vendor/violations`). |
| **`INSPECTOR`** | Field operations dashboard (`/inspector/dashboard`), permit lookup and QR check, zone compliance violation recording (`INR / ₹`), vendor verification & exception review queue (`/inspector/verification`), assisted registration (`/assisted/register`). |
| **`VOLUNTEER`** | Assisted 5-step vendor registration (`/assisted/register`) for vendors who need help onboarding. |
| **`ADMIN`** | Admin dashboard (`/admin/dashboard`), allocation window & seeded P1 draw execution (`/admin/applications`, `POST /admin/draw`), approve/reject/override `SELECTED` allocations, permit management (`/admin/permits`), violations ledger (`/admin/violations`), complaints queue (`/admin/complaints`), analytics & reports (`/admin/reports`), and access to inspector verification review (`/inspector/verification`). |

---

## 3. System Architecture

VendorSpot is a multi-module Maven project with a separate offline Python ML pipeline and a cloud-safe SQL initialization bundle.

```text
VendorSpot/
├── pom.xml                  # Multi-module Maven aggregator (svp-core, svp-web)
├── Dockerfile               # Two-stage Java 17 build + slim Alpine JRE runtime (512 MB tuned)
├── .dockerignore
├── svp-core/                # P1 plain-JDBC backend library (models, DAOs, allocation/draw/waitlist)
│   ├── sql/                 # Local schema, seed, migrations (001–003), Bengaluru demo seed
│   └── src/                 # com.svp.{model,dao,service,util} + JUnit 5 integration tests
├── svp-web/                 # Spring Boot 3.3.5 web app (Thymeleaf, Spring Security, PDF/QR, PWA)
│   └── src/                 # Controllers, services, security, templates, i18n, static assets, tests
├── ml/                      # Offline Python / scikit-learn synthetic simulator, trainer & exporter
│   └── artifacts/           # Exported JSON artifacts bundled into Docker runtime
├── deploy/cloud-sql/        # Ordered MySQL 8/9 cloud initialization scripts (01–06) + guide
└── docs/                    # Technical contract, notes, tasks, and handover PDF
```

```mermaid
flowchart LR
    U["Browser / PWA (EN / KN / HI)"] --> W["svp-web (Spring Boot 3.3.5 + Thymeleaf)"]
    W --> S["Spring Security (BCrypt + RBAC)"]
    W --> J["JDBC Services + P1 Db Bridge"]
    J --> C["svp-core (Eligibility, Draw, Waitlist, Permits)"]
    J --> DB[("MySQL 8 / 9 (HikariCP)")]
    C --> DB
    ML["ml/ (Python + scikit-learn)"] -.->|"Offline JSON export"| ART["slot_demand_export.json & category_demand_export.json"]
    ART --> W
```

### Key Architectural Bridges
- **Shared DataSource Bridge:** `P1DataSourceConfig` binds `svp-core`'s `com.svp.util.Db` helper to the Spring-managed `HikariDataSource`, ensuring P1 DAOs and Spring JDBC services share one connection pool.
- **Dual Profile Support:**
  - `dev` — H2 in-memory database with legacy JPA entities/repositories for quick local exploration.
  - `mysql-test` / `mysql` — Authoritative MySQL schema accessed via `svp-core` DAOs and Spring `JdbcTemplate` services. Hibernate DDL generation (`ddl-auto=none`) and legacy hourly JPA permit-expiry scheduling (`LegacySchedulingConfig`) are disabled in both MySQL profiles.

---

## 4. Technology Stack

| Layer | Technologies |
|---|---|
| **Backend** | Java 17, Spring Boot 3.3.5, Spring MVC, Spring Security, Spring JDBC (`JdbcTemplate`), plain JDBC (`svp-core`), HikariCP, Maven multi-module |
| **Frontend** | Thymeleaf, HTML5, CSS3 (Warm Paper + Forest Ink theme), vanilla JavaScript, Leaflet + OpenStreetMap tiles, Web App Manifest + Service Worker (`sw.js`, `pwa.js`) |
| **Localization** | Spring `MessageSource` bundles: `messages.properties` (`en`), `messages_kn.properties` (`kn`), `messages_hi.properties` (`hi`) |
| **Database** | MySQL 8.0 / 9.x (primary integrated & cloud DB), H2 (in-memory `dev` profile) |
| **PDF & QR** | `PdfCertificateService` + ZXing QR generation + `PermitTokenService` (HMAC-SHA256 derivation, SHA-256 hash stored in DB) |
| **AI / ML (Offline)** | Python 3.12, scikit-learn (`RandomForestRegressor`), pandas/numpy (training/export only; Python is **not** shipped in the Docker runtime) |
| **Testing** | JUnit 5, Spring Boot Test (`MockMvc`), `TestDbGuard` (`svp-core`), `MySqlCiTestDatabaseGuard` (`svp-web`) |
| **Deployment** | Docker (Eclipse Temurin 17 JRE Alpine), Railway (web service + private-networked MySQL with persistent volume) |

---

## 5. Authentication & Role-Based Access Control

- **Password hashing:** `BCryptPasswordEncoder` (vendors choose a 4-digit numeric PIN; staff/admin accounts use strong passwords).
- **MySQL login:** `JdbcUserDetailsService` authenticates users by normalized phone number or email against `users` and loads authorities from `role` / `user_role_assignments`.
- **Method & URL security:** `SecurityConfig` restricts `/vendor/**` to `VENDOR`, `/volunteer/**` to `VOLUNTEER`, `/assisted/**` to `INSPECTOR`/`VOLUNTEER`/`ADMIN`, `/inspector/**` to `INSPECTOR`/`ADMIN`, and `/admin/**` to `ADMIN`. Public routes include `/`, `/zones`, `/zones/map`, `/register/**`, `/login`, `/verify/**`, `/offline`, `/health`, and static PWA/CSS/JS assets.
- **One-time admin bootstrap:** `MysqlAdminBootstrapRunner` runs only when `APP_ADMIN_BOOTSTRAP_ENABLED=true` and no `ADMIN` account exists yet. It enforces strong password rules (min 12 chars, upper/lower/digit/special). Disable it immediately after initial admin creation.
- **Sanitized error handling:** `GlobalExceptionHandler` and `application.properties` (`server.error.include-message=never`, `include-stacktrace=never`, `include-exception=false`, `include-binding-errors=never`) prevent SQL statements, table/column names, stack traces, or exception messages from leaking in HTML or JSON error responses.

---

## 6. Vendor Registration & Verification Workflow

### 5-Step Registration Wizard (`/register` or `/assisted/register`)
1. **Step 1 — Identity:** Full Name (`name`, required, min 2 chars) and optional Government ID (`idNumber`).
2. **Step 2 — Contact & PIN:** Unique mobile number (`phone`), 4-digit numeric PIN (`pin` + `confirmPin`), optional unique `email`.
3. **Step 3 — Photo:** Optional vendor photo upload (stored as BLOB in MySQL, max 5 MB).
4. **Step 4 — Category:** Required vending category (mapped to P1 categories: `Fruits & vegetables`, `Food & beverages`, `Clothing`, `Flowers`, `Other`).
5. **Step 5 — Location & Business:** Current selling locality/landmark (Bengaluru demo options or custom text), optional GPS coordinates, optional residential address, and optional business name.

### Risk-Based Verification & Peer Vouching
Configured via `svp.verification.*` in `application.properties`:
- New registrations start as `PENDING` (`review_state = NEW` or `FLAGGED_FOR_REVIEW`).
- Auto-computed risk flags: `MISSING_ID_NUMBER`, `MISSING_PHOTO`, `MISSING_LOCATION`, `DUPLICATE_PHONE_CONFLICT`, `DUPLICATE_ID_CONFLICT`.
- **Path 1 — Peer-Vouch Auto-Verification:** When `auto-verify-enabled=true`, zero risk flags exist, and at least `min-peer-vouches` (`2` by default) distinct already-`VERIFIED` vendors submit vouches via `PeerVouchService` (row-locked in ascending `vendor_id` order to avoid deadlocks), the vendor becomes `VERIFIED` (`AUTO_VERIFIED`).
- **Path 2 — Staff Verification Review:** An `ADMIN` or `INSPECTOR` reviews pending/flagged vendors at `/inspector/verification`, provides a mandatory reason, and verifies (`STAFF_VERIFIED`) or rejects (`STAFF_REJECTED`). Every decision is logged in `audit_log`.

---

## 7. Application, P1 Allocation Draw, Waitlist & Approval

### Eligibility Check (`EligibilityService`)
Before submitting an application into an allocation window, `svp-core` verifies:
1. Vendor exists and `verification = 'VERIFIED'`.
2. Vendor has a non-blank category.
3. Allocation window exists and `status = 'OPEN'`.
4. Vendor has not already applied to that window (`DUPLICATE_APPLICATION` prevented).

### Hybrid Allocation Algorithm (`DrawService` + `AllocationScorer`)
Each category-compatible preference is scored out of **100 points**:

| Criterion | Max Points |
|---|---:|
| Category allowed in target zone | 40 |
| Preferred zone match | 20 |
| No overlapping date/shift conflict | 15 |
| Application submission order (`15 × (N - r) / (N - 1)`, or `15` when `N = 1`) | 15 |
| Verified vendor | 10 |
| **Total** | **100** |

Draw execution sequence (single JDBC transaction, window locked `FOR UPDATE`):
1. Applications with no category-compatible preference are marked `INELIGIBLE` (`NO_VALID_CATEGORY_PREFERENCE`).
2. Eligible applications are ranked by descending highest score; **only equal-score ties are shuffled** using the recorded seed (`SecureRandom` if omitted).
3. Preferences are attempted in ranked order via `PermitDao.holdSlot(...)`.
4. First available compatible slot reserves a permit (`permit.status = 'RESERVED'`) and sets `application.status = 'SELECTED'`.
5. Vendors whose compatible choices are all taken are appended to `waitlist` (per `window_id`, `zone_id`, `shift`) and marked `WAITLISTED`.
6. Draw seed and order are persisted in `draw_log`; the window transitions to `DRAWN`. Repeated draws on a `DRAWN` window are rejected.

### Admin Review & Automatic Permit Activation (`AdminAllocationService`)
- **`SUBMITTED` applications:** Row-level action buttons are intentionally hidden on `/admin/applications` until after the P1 draw selects an application.
- **Approve (`SELECTED` → `APPROVED`):** Atomically activates the linked `RESERVED` permit to `ACTIVE`, generates `permit_number` (`SVP-{year}-{6-digit permitId}`), and logs both `APPLICATION` and `PERMIT` audit entries. No separate "Issue Permit" step is required.
- **Reject (`SELECTED` → `REJECTED`):** Requires a non-blank reason, cancels the `RESERVED` permit (`CANCELLED`), logs audit entries, and automatically invokes `WaitlistService.promoteForSlot(...)` to promote the next `WAITING` vendor.
- **Override (`SELECTED` → `SELECTED`):** Atomically releases the old reservation and holds a new eligible slot/shift with an audit reason.

---

## 8. Digital Permits, PDF Certificates & QR Verification

- **Permit view:** Approved vendors view their active permit details at `/vendor/permit` and application history at `/vendor/applications`.
- **PDF certificate:** `GET /permits/certificate/{vendorCode}` enforces ownership (owning `VENDOR` or `ADMIN`/`INSPECTOR`), requires an `ACTIVE` non-expired permit (otherwise returns HTTP `400`), and streams a PDF containing vendor, zone, slot, shift, permit number, validity dates, and an embedded QR verification URL.
- **Secure QR tokens (`PermitTokenService`):**
  - Tokens are derived with HMAC-SHA256 using `APP_PERMIT_TOKEN_SECRET`.
  - Only the **SHA-256 hash** (`permit.verification_token_hash`, unique index `uq_permit_token_hash`) and `token_issued_at` are persisted in MySQL.
  - Public scan URL: `GET /verify/p/{token}` returns verification status (`VALID`, `EXPIRED`, `SUSPENDED`, or `INVALID_TOKEN`) without exposing sensitive contact details.
  - Bare `GET /verify` returns a clean HTTP `404` (`Verification Token Required`).
  - Legacy `GET /verify/{vendorCode}` is restricted to staff (`ADMIN`/`INSPECTOR`) or the owning `VENDOR`; unauthenticated requests see `INVALID_TOKEN`.

---

## 9. AI / ML Demand Prediction & Opportunity Scoring

The `ml/` directory contains a reproducible offline pipeline that keeps three concepts strictly separated:
1. **Consumer demand potential** — predicted by a `RandomForestRegressor` (`rf-synth-v1`) using demand-only features.
2. **Vendor competition / saturation** — computed live in Java (`MarketOpportunityService`) from actual database occupancy and pending applications per `(zone, shift)`.
3. **Vendor opportunity** — rule-based score combining predicted demand, live competition, and available slots. Restricted zones (`vending_allowed = 0`, e.g., Zone 4 `School Gate`) always return `RESTRICTED`.

### Synthetic Evaluation Summary (`ml/evaluation_report.md`)

> **Important Limitation:** These metrics are evaluated strictly on **2,400 synthetic simulator scenarios** (seed `42`, 1,920 train / 480 stratified test, Gaussian target noise `σ = 7.5`). They do **not** prove real-world Bengaluru footfall or vendor revenue prediction accuracy.

| Model | MAE | RMSE | R² | Derived Level Accuracy | Macro-F1 |
|---|---:|---:|---:|---:|---:|
| Baseline: Global Mean | 12.703 | 16.075 | -0.000 | 0.650 | 0.263 |
| Baseline: `area_type` Mean | 11.304 | 14.437 | 0.193 | 0.650 | 0.263 |
| **Random Forest Regressor** | **7.158** | **8.943** | **0.690** | **0.733** | **0.637** |

- Leave-One-Zone-Out (LOZO) synthetic diagnostic pooled MAE: **`7.945`**, RMSE: **`9.936`**, R²: **`0.608`**.
- **Runtime exports:** `ml/artifacts/slot_demand_export.json` and `ml/artifacts/category_demand_export.json` are bundled into the Docker image and read by `svp-web` at runtime. Raw `.joblib` models, `.venv/`, and CSVs are excluded from Git and Docker.
- See [`ml/README.md`](ml/README.md), [`ml/DATA_DICTIONARY.md`](ml/DATA_DICTIONARY.md), and [`ml/evaluation_report.md`](ml/evaluation_report.md) for full details.

---

## 10. Database Structure & Isolation Strategy

The cloud-safe MySQL initialization bundle (`deploy/cloud-sql/`) creates **19 tables** and seeds the Bengaluru demo baseline (`6` zones, `40` slots / `80` shift-spots, `15` zone-category mappings, `72` synthetic `slot_demand` rows, `1` `OPEN` allocation window, and `0` demo users/permits).

Key database-enforced invariants on `permit`:
- `uq_slot_once` — prevents two `RESERVED`/`ACTIVE` permits for the same `(slot_id, shift)`.
- `uq_vendor_once` — prevents one vendor from holding two `RESERVED`/`ACTIVE` permits simultaneously.
- `uq_permit_number` — unique issued permit numbers.
- `uq_permit_token_hash` — unique SHA-256 QR token hashes.

### Three-Database Local Separation
| Database | Purpose | Automated Test Access |
|---|---|---|
| `svp` | Local development/application database | **Never** |
| `svp_test` | Preserved Bengaluru demo database | **Never** |
| `svp_ci_test` | Disposable CI integration-test database | **Only allowed target** (enforced by `TestDbGuard` and `MySqlCiTestDatabaseGuard`) |

---

## 11. Prerequisites & Local Setup

### Prerequisites
- **JDK 17+** (verified with Java 17 in Docker and Java 26 locally)
- **Apache Maven 3.9+**
- **MySQL 8.0+ / 9.x** (required only for `mysql` / `mysql-test` profiles and MySQL integration tests)
- **Docker** (optional, for local container builds)
- **Python 3.12+** (optional, only for regenerating `ml/` synthetic exports)

### Quick Start — H2 In-Memory (`dev` Profile)
From the repository root (`VendorSpot/`):

```powershell
mvn -pl svp-web spring-boot:run
```

Open `http://localhost:8080`. The `dev` profile uses H2 in memory (`ddl-auto=create-drop`) and seeds sample development data via `DevDataInitializer`.

### Local MySQL Setup (`mysql-test` / `mysql`)
1. Copy `svp-core/src/main/resources/db.properties.example` to `svp-core/src/test/resources/db.properties` and configure it to point strictly to `svp_ci_test`. (Never commit `db.properties`.)
2. Initialize a fresh empty MySQL database using the scripts in `deploy/cloud-sql/` in exact order (`01` → `06`), stopping on any error (do **not** use `--force`). See [`deploy/cloud-sql/README.md`](deploy/cloud-sql/README.md).
3. Export the required environment variables (see below) and run:

```powershell
mvn -pl svp-web spring-boot:run
```

---

## 12. Environment Variables

Use placeholders locally and in cloud dashboards — **never commit real credentials or secrets**.

| Variable | Required In | Description / Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | All | `dev` (default), `mysql-test`, `mysql`, or `prod` |
| `PORT` | Cloud / Optional | HTTP listen port (default: `8080`) |
| `SVP_DB_URL` | `mysql` | JDBC URL, e.g. `jdbc:mysql://<HOST>:<PORT>/<DB_NAME>?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata` |
| `SVP_DB_USERNAME` | `mysql` | Database username placeholder: `<DB_USERNAME>` |
| `SVP_DB_PASSWORD` | `mysql` | Database password placeholder: `<DB_PASSWORD>` |
| `SVP_DB_POOL_MAX` | `mysql` | HikariCP max pool size (default: `5`) |
| `SVP_DB_POOL_MIN_IDLE` | `mysql` | HikariCP min idle connections (default: `0`) |
| `SVP_DB_POOL_IDLE_TIMEOUT_MS` | `mysql` | HikariCP idle timeout in ms (default: `60000`) |
| `SVP_CI_DB_URL` | `mysql-test` / CI | Isolated CI MySQL URL targeting `svp_ci_test` |
| `SVP_CI_DB_USERNAME` | `mysql-test` / CI | Isolated CI database username |
| `SVP_CI_DB_PASSWORD` | `mysql-test` / CI | Isolated CI database password |
| `APP_PERMIT_TOKEN_SECRET` | `mysql` | Persistent random secret used to HMAC-derive permit QR tokens (**back this up** — changing it invalidates existing QR tokens) |
| `APP_PUBLIC_BASE_URL` | `mysql` / Cloud | Public HTTPS base URL embedded in permit QR codes, e.g. `https://<your-app-domain>` |
| `APP_ISSUING_AUTHORITY` | Optional | Certificate header authority name (default: `Municipal Street Vending Authority`) |
| `APP_AI_CATEGORY_DEMAND_EXPORT_PATH` | `mysql` | Path to `category_demand_export.json` (Docker default: `/app/ml/artifacts/category_demand_export.json`) |
| `APP_AI_SLOT_DEMAND_EXPORT_PATH` | `mysql` | Path to `slot_demand_export.json` (Docker default: `/app/ml/artifacts/slot_demand_export.json`) |
| `APP_ADMIN_BOOTSTRAP_ENABLED` | `mysql` | `false` by default; set `true` only once on a fresh DB to create the initial `ADMIN` |
| `APP_ADMIN_BOOTSTRAP_EMAIL` | Bootstrap only | Initial administrator email placeholder |
| `APP_ADMIN_BOOTSTRAP_PASSWORD` | Bootstrap only | Strong password (12+ chars, upper/lower/digit/special). **Remove after first login** |
| `APP_ADMIN_BOOTSTRAP_NAME` | Optional | Initial admin display name (default: `Municipal Administrator`) |
| `APP_ADMIN_BOOTSTRAP_PHONE` | Optional | Initial admin phone number |

---

## 13. Running the Application & Tests

### Full Maven Test Suite (with Isolated MySQL CI Database)
Set `SVP_CI_DB_URL`, `SVP_CI_DB_USERNAME`, and `SVP_CI_DB_PASSWORD` targeting `svp_ci_test` (and ensure `svp-core/src/test/resources/db.properties` also targets `svp_ci_test`), then run from `VendorSpot/`:

```powershell
mvn test
```

Without `SVP_CI_DB_PASSWORD` set, the MySQL CI-gated `svp-web` integration tests skip safely via `@EnabledIfEnvironmentVariable`.

### Latest Recorded Full Regression Result (`svp_ci_test`)

| Module | Tests Run | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `svp-core` | 39 | 0 | 0 | 0 |
| `svp-web` | 76 | 0 | 0 | 0 |
| **Total** | **115** | **0** | **0** | **0** |

*Includes `LocalMultiVendorAllocationScenarioTest` (8-vendor scenarios A–H, waitlist promotion, duplicate prevention, determinism), `ProductionSafetyRegressionTest` (error sanitization, `/verify` 404, guarded legacy admin routes, INR/₹ display), `MySqlAllocationIntegrationTest`, `MySqlControllerIntegrationTest`, and `VendorPermitSystemTests` (H2 `dev` profile).*

---

## 14. Docker & Railway Deployment Architecture

### Local Docker Build
From the repository root (`VendorSpot/`):

```powershell
docker build -t vendorspot:local .
```

The root `Dockerfile` performs a two-stage build:
1. **Builder (`maven:3.9.9-eclipse-temurin-17`):** Copies `pom.xml`, `svp-core/src/main`, and `svp-web/src/main` (excluding tests and local `db.properties`) and packages the executable JAR.
2. **Runtime (`eclipse-temurin:17-jre-alpine`):** Runs as non-root `appuser`, bundles only the JAR plus `ml/artifacts/category_demand_export.json` and `ml/artifacts/slot_demand_export.json`, sets `SPRING_PROFILES_ACTIVE=mysql`, exposes `8080`, and applies 512 MB container JVM flags (`-XX:MaxRAMPercentage=55.0 -XX:+UseSerialGC -Xss256k`).

### Railway Deployment Summary
- **Web service:** Built from root `/Dockerfile`, healthcheck path `/health`, connected to MySQL over private networking (`SVP_DB_URL` using internal host/port).
- **Database service:** MySQL with attached persistent volume and public database networking disabled. Initialized once using `deploy/cloud-sql/01` → `06` (see [`deploy/cloud-sql/README.md`](deploy/cloud-sql/README.md)).
- **First admin setup:** Temporarily set `APP_ADMIN_BOOTSTRAP_ENABLED=true`, `APP_ADMIN_BOOTSTRAP_EMAIL`, and `APP_ADMIN_BOOTSTRAP_PASSWORD`, start once to provision `user_id=1`, then immediately set `APP_ADMIN_BOOTSTRAP_ENABLED=false` and remove `APP_ADMIN_BOOTSTRAP_PASSWORD`.
- **Keep `APP_PERMIT_TOKEN_SECRET` persistent** across redeploys so issued QR permit PDFs remain verifiable.

---

## 15. Current Limitations & Future Improvements

1. **Legacy JPA admin routes guarded in MySQL mode:** `/admin/zones/**`, `/admin/vendors/**`, and `/admin/users/**` currently redirect to `/admin/dashboard` with a warning banner in MySQL mode because those legacy handlers still target Hibernate/JPA entities (`microzones`, `vendors`, `users.id`) rather than P1 JDBC tables. Their H2 `dev` behavior remains intact. Migrating them to JDBC (including safe multi-admin role management) is future work.
2. **Synthetic AI/ML data:** Demand predictions use synthetic scenarios (`rf-synth-v1`) rather than measured municipal footfall or sales data. Real-world deployment requires calibrating or retraining on actual municipal data.
3. **Global vendor permit uniqueness:** `uq_vendor_once` prevents a vendor from holding multiple `ACTIVE`/`RESERVED` permits globally across all dates/shifts, whereas `AllocationScorer` checks date/shift overlap.
4. **Empty `Actions` cell for `SUBMITTED` applications:** On `/admin/applications`, action buttons intentionally render only when `app.status == 'SELECTED'` (after the P1 draw). Adding a muted *"Awaiting P1 draw"* label would improve clarity.
5. **Single-admin bootstrap:** `MysqlAdminBootstrapRunner` provisions only the first `ADMIN` account when zero admins exist.
6. **PWA offline scope:** Public pages (`/`, `/zones`, `/zones/map`) support offline caching of previously visited responses; authenticated routes remain network-only for security.

---

## 16. Documentation Index

| File | Description |
|---|---|
| [`README.md`](README.md) | Repository overview, architecture, setup, testing, and deployment |
| [`AGENTS.md`](AGENTS.md) | Coding-agent guidelines and safety rules |
| [`deploy/cloud-sql/README.md`](deploy/cloud-sql/README.md) | Ordered cloud MySQL initialization, verification & backup/recovery guide |
| [`ml/README.md`](ml/README.md) | Synthetic market simulator, model training & JSON exporter guide |
| [`ml/DATA_DICTIONARY.md`](ml/DATA_DICTIONARY.md) | Feature definitions and data schema for `ml/` |
| [`ml/evaluation_report.md`](ml/evaluation_report.md) | Synthetic benchmark metrics, feature importance & LOZO diagnostic |
| [`docs/CONTRACT.md`](docs/CONTRACT.md) | Original P1 backend technical contract |
| [`docs/NOTES.md`](docs/NOTES.md) | Implementation notes |
| [`docs/TASKS.md`](docs/TASKS.md) | Historical task checklist |
| [`docs/HANDOVER.pdf`](docs/HANDOVER.pdf) | Team handover document |
