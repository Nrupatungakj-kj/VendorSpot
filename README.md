<div align="center">

<img src="svp-web/src/main/resources/static/icons/icon-192.png" alt="VendorSpot Icon" width="88" height="88" />

# VendorSpot

### Intelligent Micro-Zone Allocation & Digital Street Vendor Permit Platform

*Transparent, database-enforced vending slot allocation, seeded hybrid draws, multilingual vendor onboarding, tamper-resistant QR permits, and advisory market opportunity insights.*

<p>
  <img src="https://img.shields.io/badge/Java-17-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17" />
  <img src="https://img.shields.io/badge/Spring_Boot-3.3.5-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot 3.3.5" />
  <img src="https://img.shields.io/badge/MySQL-8_%2F_9-4479A1?style=flat-square&logo=mysql&logoColor=white" alt="MySQL 8/9" />
  <img src="https://img.shields.io/badge/Thymeleaf-SSR_%2B_PWA-005F0F?style=flat-square&logo=thymeleaf&logoColor=white" alt="Thymeleaf SSR + PWA" />
  <img src="https://img.shields.io/badge/scikit--learn-Random_Forest-F7931E?style=flat-square&logo=scikitlearn&logoColor=white" alt="scikit-learn" />
  <img src="https://img.shields.io/badge/Docker-Alpine_JRE_17-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker" />
  <img src="https://img.shields.io/badge/Deployed_on-Railway-0B0D0E?style=flat-square&logo=railway&logoColor=white" alt="Railway" />
</p>

<p>
  <a href="https://secure-growth-production-018abd82.up.railway.app"><strong>Production App</strong></a> ·
  <a href="https://secure-growth-production-018abd82.up.railway.app/zones/map"><strong>Interactive Map</strong></a> ·
  <a href="https://secure-growth-production-018abd82.up.railway.app/health"><strong>Health Check</strong></a> ·
  <a href="#system-architecture"><strong>Architecture</strong></a> ·
  <a href="#local-installation--setup"><strong>Local Setup</strong></a> ·
  <a href="#testing--verification"><strong>Tests</strong></a>
</p>

</div>

---

> **Demo & Synthetic Data Disclosure:** The seeded Bengaluru micro-zones (`BLR-KRM`, `BLR-MAJ`, `BLR-BSV`, `Z-4`, `BLR-JYN`, `BLR-GNB`) and the AI/ML demand predictions (`rf-synth-v1`) use **simulated demonstration data**, not official municipal records or real-world footfall/sales measurements.

---

## Table of Contents

- [At-a-Glance Engineering Metrics](#at-a-glance-engineering-metrics)
- [Live Deployment & Application Access](#live-deployment--application-access)
- [Why VendorSpot? (Problem vs. Solution)](#why-vendorspot-problem-vs-solution)
- [Platform Features by Role](#platform-features-by-role)
- [Application Screenshots & UI Showcase](#application-screenshots--ui-showcase)
- [System Architecture](#system-architecture)
- [Core End-to-End Workflow](#core-end-to-end-workflow)
- [AI & Machine Learning Pipeline](#ai--machine-learning-pipeline)
- [Technology Stack](#technology-stack)
- [Database Design](#database-design)
- [Key Application Routes & Endpoints](#key-application-routes--endpoints)
- [Local Installation & Setup](#local-installation--setup)
- [Testing & Verification](#testing--verification)
- [Railway Deployment Architecture](#railway-deployment-architecture)
- [Security & Data Integrity](#security--data-integrity)
- [Limitations & Roadmap](#limitations--roadmap)
- [Project Structure](#project-structure)
- [Contribution, License & Acknowledgements](#contribution-license--acknowledgements)

---

## At-a-Glance Engineering Metrics

| Dimension | Verified Value |
|---|---|
| **Maven Modules** | `2` (`svp-core` v`0.1.0` plain JDBC core + `svp-web` v`1.1.0` Spring Boot web app) |
| **Database Schema** | `19` MySQL tables (`deploy/cloud-sql/` scripts `01`–`06`) with DB-enforced slot & vendor exclusivity |
| **Demo Geography** | `6` Bengaluru micro-zones (`5` vending-enabled, `1` restricted School Gate), `40` slots / `80` shift-spots |
| **Localization** | `3` languages: English (`en`), Kannada (`kn`), Hindi (`hi`) |
| **User Roles** | `4` authenticated roles (`VENDOR`, `INSPECTOR`, `VOLUNTEER`, `ADMIN`) + public verification |
| **AI / ML Dataset** | `2,400` synthetic scenarios (seed `42`), `RandomForestRegressor` (`rf-synth-v1`), `72` seeded `slot_demand` rows |
| **Automated Tests** | **`115 / 115` automated tests passed** with isolated MySQL CI database (`svp_ci_test`) configured (`svp-core`: `39`, `svp-web`: `76`, `0` failed, `0` errors). `41` MySQL integration tests are skipped when `SVP_CI_DB_PASSWORD` is unavailable. |
| **Container Runtime** | Multi-stage Docker (`eclipse-temurin:17-jre-alpine`), non-root `appuser`, tuned for `512 MB` RAM |
| **Cloud Platform** | Railway (Web service + private-networked MySQL with persistent volume) |

---

## Live Deployment & Application Access

| Surface | URL / Path | Auth Required | Notes |
|---|---|---|---|
| **Production App** | [secure-growth-production-018abd82.up.railway.app](https://secure-growth-production-018abd82.up.railway.app) | Public | Landing page, portal navigation, EN/KN/HI switcher |
| **Health Endpoint** | [`/health`](https://secure-growth-production-018abd82.up.railway.app/health) | Public | Returns HTTP `200` JSON `{"status":"ok"}` |
| **Zones Directory** | [`/zones`](https://secure-growth-production-018abd82.up.railway.app/zones) | Public | All 6 Bengaluru demo zones, capacities & allowed categories |
| **Interactive Map** | [`/zones/map`](https://secure-growth-production-018abd82.up.railway.app/zones/map) | Public | Leaflet map, slot/shift availability & synthetic AI panel |
| **Vendor Registration** | [`/register`](https://secure-growth-production-018abd82.up.railway.app/register) | Public | 5-step wizard (`?lang=en\|kn\|hi`) |
| **Sign In** | [`/login`](https://secure-growth-production-018abd82.up.railway.app/login) | Public | Mobile number or email + PIN/password |
| **QR Verification** | `/verify/p/{token}` | Public | Token-based permit check (bare `/verify` returns HTTP `404`) |
| **Role Dashboards** | `/vendor/dashboard`, `/inspector/dashboard`, `/assisted/register`, `/admin/dashboard` | Authenticated | Redirected via `/dashboard` based on assigned role |

> **Access Note:** Public demonstration credentials are **not** published in this repository. To explore authenticated vendor workflows, register a vendor account via `/register`. Staff and administrator accounts are provisioned securely via server-side bootstrap (`APP_ADMIN_BOOTSTRAP_ENABLED`).

---

## Why VendorSpot? (Problem vs. Solution)

| Real-World Problem | How VendorSpot Solves It |
|---|---|
| **Unstructured spot allocation** causes overcrowding and informal disputes over prime vending spaces. | Models zones, individual slots, `MORNING`/`EVENING` shifts, and category restrictions explicitly in MySQL. |
| **Opaque selection** erodes trust when demand exceeds available capacity. | Executes a deterministic **100-point suitability score** + seeded random tie-breaking draw logged in `draw_log`. |
| **Double-booking under concurrency** when multiple applications target the same spot. | Enforces `uq_slot_once` and `uq_vendor_once` directly in MySQL alongside row-level `FOR UPDATE` locking. |
| **Lost or forged paper permits** slow down field inspections. | Automatically activates permit numbers (`SVP-YYYY-XXXXXX`), streams PDF certificates, and embeds HMAC-derived QR tokens verified publicly at `/verify/p/{token}`. |
| **Language & accessibility barriers** limit vendor participation. | Delivers a 5-step wizard, assisted registration mode for volunteers/inspectors, PWA offline public pages, and full EN/KN/HI UI localization. |
| **Blind site selection** makes it hard for vendors to gauge crowded vs. open shifts. | Separates synthetic demand estimates, live occupancy competition, and rule-based opportunity scores inside `/zones/map`. |

---

## Platform Features by Role

### Public (Unauthenticated)
- Portal home (`/`), micro-zone directory (`/zones`), and interactive Leaflet Bengaluru map (`/zones/map`) with slot/shift switching and synthetic AI demand/opportunity indicators.
- Language switching (`?lang=en`, `?lang=kn`, `?lang=hi`).
- Installable Progressive Web App (`manifest.webmanifest`, `sw.js`, `pwa.js`) with offline fallback (`/offline`) and public-page caching for `/`, `/zones`, and `/zones/map`.
- Public permit QR verification at `/verify/p/{token}` (returns `VALID`, `EXPIRED`, `SUSPENDED`, or `INVALID_TOKEN` without exposing personal contact details).

### Vendor (`VENDOR`)
- 5-step self-registration (`/register`) with optional government ID, optional photo upload, vending category, and Bengaluru selling locality/landmark.
- Vendor dashboard (`/vendor/dashboard`) displaying verification status, peer-vouch submission (`POST /vendor/vouch`), active permit summary, and recent applications.
- Application submission (`/vendor/apply`) with ranked slot and `MORNING`/`EVENING` shift preferences into an `OPEN` allocation window.
- Application history (`/vendor/applications`), active digital permit view (`/vendor/permit`), PDF certificate download (`/permits/certificate/{vendorCode}`), complaints/appeals (`/vendor/complaints`), and violations ledger (`/vendor/violations`).

### Inspector (`INSPECTOR`) & Volunteer (`VOLUNTEER`)
- Assisted 5-step vendor registration (`/assisted/register`) for onboarding vendors without smartphones.
- Inspector field operations dashboard (`/inspector/dashboard`) with permit lookup, QR scan entry, zone dropdown, and violation notice recording (`INR / ₹`).
- Vendor verification & exception review queue (`/inspector/verification`) to approve (`STAFF_VERIFIED`) or reject (`STAFF_REJECTED`) pending/flagged vendors with mandatory audit reasons.

### Administrator (`ADMIN`)
- Operations dashboard (`/admin/dashboard`) with occupancy across all 6 zones, vendor/application/violation totals, and quick navigation.
- Allocation window & seeded P1 draw console (`/admin/applications`, `POST /admin/draw`) with status filter tabs (`ALL`, `SUBMITTED`, `SELECTED`, `WAITLISTED`, `INELIGIBLE`, `APPROVED`, `REJECTED`).
- Transactional approval (`SELECTED` → `APPROVED` + automatic `ACTIVE` permit & permit number), rejection (with mandatory reason + automatic waitlist promotion), and manual slot override (with audit trail).
- Permits management (`/admin/permits`), violations ledger (`/admin/violations`), complaints queue (`/admin/complaints`), and zone/category analytics reports (`/admin/reports`, displayed in `₹` / `INR`).

> **Honest Status Note:** In MySQL mode, three legacy JPA admin routes (`/admin/zones/**`, `/admin/vendors/**`, `/admin/users/**`) are intentionally guarded to redirect safely to `/admin/dashboard` with a warning banner while their H2 `dev` implementations remain intact. See [Limitations & Roadmap](#limitations--roadmap).

---

## Application Screenshots & UI Showcase

*All screenshots below are genuine captures from VendorSpot (`1280×800` desktop viewport and `150 DPI` rendered PDF) using **synthetic demonstration data** only — no real personal information, credentials, or production tokens.*

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/home-en.png" alt="VendorSpot Public Home Page" width="100%" /><br/>
      <strong>1. Public Home Page (<code>/</code>)</strong>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/zones-map-ai.png" alt="Interactive Bengaluru Map & Synthetic AI Insights" width="100%" /><br/>
      <strong>2. Zone Discovery &amp; AI Map (<code>/zones/map</code>)</strong>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/vendor-dashboard.png" alt="Vendor Dashboard with Active Digital Permit" width="100%" /><br/>
      <strong>3. Vendor Dashboard (<code>/vendor/dashboard</code>)</strong>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/admin-dashboard-apps.png" alt="Admin P1 Allocation & Review Queue" width="100%" /><br/>
      <strong>4. Admin Allocation Queue (<code>/admin/applications</code>)</strong>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/screenshots/inspector-verification.png" alt="Inspector Vendor Verification Review Queue" width="100%" /><br/>
      <strong>5. Inspector Verification Queue (<code>/inspector/verification</code>)</strong>
    </td>
    <td width="50%" align="center">
      <img src="docs/screenshots/verify-valid.png" alt="Public QR Permit Verification Result" width="100%" /><br/>
      <strong>7. Public QR Verification (<code>/verify/p/{token}</code>)</strong>
    </td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/permit-pdf.png" alt="Generated Trilingual Digital Permit PDF with QR Code" width="420" /><br/>
  <strong>6. Digital Permit PDF Certificate (<code>/permits/certificate/{vendorCode}</code>)</strong>
</p>

---

## System Architecture

VendorSpot combines a plain-JDBC core allocation library (`svp-core`), a Spring Boot 3.3.5 web application (`svp-web`), an offline Python ML pipeline (`ml/`), and ordered cloud SQL scripts (`deploy/cloud-sql/`).

```mermaid
flowchart TB
    subgraph Client["Client Layer"]
        B["Browser / Installable PWA<br/>(Thymeleaf SSR · Leaflet · EN/KN/HI)"]
    end

    subgraph Web["svp-web (Spring Boot 3.3.5 · Java 17)"]
        SEC["Spring Security<br/>(BCrypt · RBAC · CSRF)"]
        CTRL["MVC Controllers<br/>(Home, Registration, Vendor,<br/>VerificationReview, Inspector, Admin, File)"]
        SVC["Web & JDBC Services<br/>(AdminAllocation, JdbcRegistration,<br/>VendorVerification, PeerVouch,<br/>MarketOpportunity, PermitToken, PdfCertificate)"]
        BRIDGE["P1DataSourceConfig<br/>(Binds com.svp.util.Db to HikariCP)"]
    end

    subgraph Core["svp-core (Plain JDBC Core Library)"]
        P1["Eligibility · AllocationScorer · DrawService<br/>WaitlistService · ApplicationService · PermitDao · AuditDao"]
    end

    subgraph Data["Persistence Layer"]
        MYSQL[("MySQL 8 / 9<br/>(19 tables · HikariCP pool)")]
        H2[("H2 In-Memory<br/>(dev profile only)")]
    end

    subgraph ML["ml/ (Offline Python 3.12 · scikit-learn)"]
        SIM["generate_synthetic_data.py"] --> TRAIN["train_demand_model.py"]
        TRAIN --> EXP["export_predictions.py"]
        EXP --> JSON["slot_demand_export.json<br/>category_demand_export.json"]
    end

    B --> SEC --> CTRL --> SVC
    SVC --> P1
    SVC --> BRIDGE --> MYSQL
    P1 --> BRIDGE
    CTRL -.->|"dev profile"| H2
    JSON -.->|"Bundled in Docker image<br/>(read-only advisory)"| SVC
```

### Module Responsibilities
- **`svp-core`** — Authoritative P1 allocation domain: models/records (`Vendor`, `Permit`, `Window`, `DrawApp`, `Choice`, `SlotView`, `WaitRow`, `DrawResult`), DAOs (`ApplicationDao`, `AuditDao`, `DrawLogDao`, `PermitDao`, `SlotDao`, `VendorDao`, `WaitlistDao`, `WindowDao`, `ZoneCategoryDao`), and transactional services (`EligibilityService`, `AllocationScorer`, `DrawService`, `WaitlistService`, `ApplicationService`).
- **`svp-web`** — Spring Boot web layer: Spring Security RBAC, 5-step registration wizard, risk-based verification & peer vouching, admin allocation orchestration, PDFBox certificate generation, ZXing QR codes, HMAC token verification, live opportunity scoring, Leaflet map UI, EN/KN/HI message bundles, PWA assets, and sanitized error handling.
- **`ml/`** — Completely offline Python pipeline for synthetic scenario generation, `RandomForestRegressor` training, permutation/LOZO evaluation, and JSON export. Python is **not** installed in the production Docker image.
- **`deploy/cloud-sql/`** — Ordered, non-destructive initialization scripts (`01`–`06`) for fresh MySQL 8/9 cloud deployments without hardcoded `USE` statements or demo credentials.

---

## Core End-to-End Workflow

```mermaid
flowchart LR
    R["1. Vendor Registration<br/>(/register · 5 steps)"] --> V["2. Verification<br/>(Staff review OR<br/>2 verified peer vouches)"]
    V --> Z["3. Zone Discovery<br/>(/zones & /zones/map)"]
    Z --> A["4. Application Submission<br/>(/vendor/apply · ranked choices)"]
    A --> W["5. OPEN Allocation Window"]
    W --> D["6. P1 Draw Execution<br/>(Seeded 100-pt hybrid draw)"]
    D --> S["SELECTED<br/>(permit RESERVED)"]
    D --> WL["WAITLISTED<br/>(per window/zone/shift)"]
    D --> IN["INELIGIBLE<br/>(category mismatch)"]
    S -->|"Admin Approve"| AP["APPROVED<br/>(permit ACTIVE + SVP-YYYY-XXXXXX)"]
    S -->|"Admin Reject + Reason"| RJ["REJECTED<br/>(permit CANCELLED)"]
    RJ -->|"WaitlistService.promoteForSlot"| S
    AP --> PDF["PDF Certificate + QR Token<br/>(/permits/certificate/{code})"]
    PDF --> QR["Public Verification<br/>(/verify/p/{token})"]
```

### Hybrid Allocation Scoring (`AllocationScorer` + `DrawService`)

| Criterion | Max Points | Rule |
|---|---:|---|
| Category matches zone | `40` | Required compatibility check via `zone_allowed_category` |
| Preferred zone match | `20` | Matches `application.preferred_zone_id` |
| No schedule conflict | `15` | Checks overlapping dates and shift |
| Application order | `0–15` | `15 × (N - r) / (N - 1)` (or `15` when `N = 1`) |
| Verified vendor | `10` | `vendor_profile.verification = 'VERIFIED'` |
| **Total** | **`100`** | Ties shuffled deterministically with recorded seed |

**Key business rules verified by automated tests:**
- **Duplicate prevention:** One application per `(vendor, window)` (`DUPLICATE_APPLICATION`); one `RESERVED`/`ACTIVE` permit per `(slot_id, shift)` (`SLOT_TAKEN`) and per vendor (`VENDOR_ALREADY_HOLDS`).
- **Second-preference fallback:** If preference `#1` is taken by a higher-ranked vendor, the draw automatically attempts preference `#2`, `#3`, etc.
- **Automatic waitlist promotion:** Rejecting a `SELECTED` application cancels its `RESERVED` permit and atomically promotes the next `WAITING` vendor for that `(window_id, zone_id, shift)`.
- **Automatic permit issuance on approval:** `AdminAllocationService.approveSelectedApplication(...)` atomically updates `application.status` (`SELECTED` → `APPROVED`), activates `permit.status` (`RESERVED` → `ACTIVE`), assigns `permit_number` (`SVP-{year}-{6-digit permitId}`), and logs audit rows.
- **Empty `Actions` cell before draw:** On `/admin/applications`, row-level `Approve` / `Reject` / `Override` buttons appear only when `app.status == 'SELECTED'`.
- **Reproducibility:** Same `seed` on identical applications produces the exact same draw order (`draw_log`).

---

## AI & Machine Learning Pipeline

VendorSpot explicitly separates **three independent signals** so vendors and reviewers are never shown a misleading blended score:

1. **Consumer Demand Potential (`RandomForestRegressor`, offline Python)** — Trained on demand-only features (`zone_id`, `area_type`, `shift`, `day_of_week`, `category`, `weather`, `is_weekend`, `local_event`, `footfall_proxy`, `estimated_demand_signal`). Competition and capacity features are strictly excluded to avoid target leakage.
2. **Vendor Competition (Live Java SQL)** — Computed dynamically in `MarketOpportunityService` from real MySQL occupancy (`permit.holds_slot = 1`) and pending applications:
   $$\text{competitionRatio} = \text{clamp}\!\left(\frac{\text{activeVendors} + 0.5 \times \text{pendingApplications}}{\text{totalSlots}},\, 0.0,\, 2.0\right)$$
   Thresholds: `HIGH` (`≥ 0.85`), `MEDIUM` (`≥ 0.45`), `LOW` (`< 0.45`).
3. **Vendor Opportunity Score (Rule-Based Java)** — Combines predicted demand with live headroom and remaining slot capacity:
   $$\text{opportunityScore} = 0.50 \times \text{demandScore} + 0.30 \times \big(\text{clamp}(1 - \text{competitionRatio}, 0, 1) \times 100\big) + 0.20 \times \left(\frac{\text{availableSlots}}{\text{totalSlots}} \times 100\right)$$
   Thresholds: `HIGH` (`≥ 65.0`), `MEDIUM` (`≥ 42.0`), `LOW` (`< 42.0`).
   - When `availableSlots == 0`, score is forced to `0.0` (`LOW`).
   - When `vending_allowed == 0` (e.g., Zone 4 `School Gate`), competition and opportunity are forced to `0.0` (`RESTRICTED`).

### Synthetic Benchmark Metrics (`ml/evaluation_report.md`)

> **Transparency Warning:** All metrics below were measured strictly on **2,400 synthetic simulator scenarios** (seed `42`, `1,920` train / `480` stratified test, noise `σ = 7.5`). They do **not** prove real-world Bengaluru footfall or vendor sales accuracy. VendorSpot is **not** an LLM-powered system.

| Model | MAE | RMSE | R² | Derived Level Accuracy | Macro-F1 |
|---|---:|---:|---:|---:|---:|
| Baseline: Global Mean | `12.703` | `16.075` | `-0.000` | `0.650` | `0.263` |
| Baseline: `area_type` Mean | `11.304` | `14.437` | `0.193` | `0.650` | `0.263` |
| **Random Forest Regressor (`rf-synth-v1`)** | **`7.158`** | **`8.943`** | **`0.690`** | **`0.733`** | **`0.637`** |

- **Leave-One-Zone-Out (LOZO) synthetic diagnostic (pooled):** MAE `7.945`, RMSE `9.936`, R² `0.608`.
- **Top permutation-importance features:** `weather` (`+3.22 MAE`), `footfall_proxy` (`+2.62 MAE`), `category` (`+1.85 MAE`), `area_type` (`+1.21 MAE`), `shift` (`+0.53 MAE`).
- See [`ml/README.md`](ml/README.md), [`ml/DATA_DICTIONARY.md`](ml/DATA_DICTIONARY.md), and [`ml/evaluation_report.md`](ml/evaluation_report.md) for full methodology.

---

## Technology Stack

| Category | Technologies & Verified Versions |
|---|---|
| **Backend** | Java `17`, Spring Boot `3.3.5`, Spring MVC, Spring Security, Spring JDBC (`JdbcTemplate`), Spring Data JPA (`dev` profile), HikariCP, plain JDBC (`svp-core`) |
| **Frontend & UI** | Thymeleaf (`thymeleaf-extras-springsecurity6`), HTML5, CSS3 (Warm Paper + Forest Ink), vanilla JS, Leaflet + OpenStreetMap tiles, PWA (`manifest.webmanifest`, `sw.js`, `pwa.js`) |
| **Localization** | Spring `MessageSource` (`messages.properties`, `messages_kn.properties`, `messages_hi.properties`) |
| **PDF & QR** | Apache PDFBox `3.0.3`, Google ZXing `3.5.3` (`core` + `javase`), HMAC-SHA256 / SHA-256 (`PermitTokenService`) |
| **Databases** | MySQL `8.0` / `9.x` (`mysql-connector-j 8.4.0`), H2 (in-memory `dev`), PostgreSQL driver (legacy `prod` profile) |
| **Machine Learning** | Python `3.12`, scikit-learn (`OneHotEncoder` + `RandomForestRegressor`), JSON runtime exports |
| **Build & Testing** | Maven (`maven-compiler-plugin 3.13.0`, `maven-surefire-plugin 3.2.5`), JUnit Jupiter `5.10.2`, Spring Boot Test (`MockMvc`), `spring-security-test` |
| **Deployment** | Docker (`maven:3.9.9-eclipse-temurin-17` builder → `eclipse-temurin:17-jre-alpine` runtime), Railway |

---

## Database Design

The cloud-safe initialization bundle in [`deploy/cloud-sql/`](deploy/cloud-sql/) creates **19 tables** in strict dependency order:

```mermaid
erDiagram
    users ||--o| vendor_profile : "has profile"
    users ||--o{ user_role_assignments : "has roles"
    vendor_profile ||--o{ vendor_vouches : "vouches / receives"
    zone ||--o{ slot : "contains"
    zone ||--o{ zone_allowed_category : "allows"
    zone ||--o{ zone_neighbor : "borders"
    slot ||--o{ slot_demand : "has estimates"
    allocation_window ||--o{ application : "accepts"
    vendor_profile ||--o{ application : "submits"
    zone ||--o{ application : "preferred zone"
    application ||--o{ application_choice : "ranks"
    slot ||--o{ application_choice : "references"
    application ||--o| waitlist : "queued on"
    application ||--o| permit : "yields"
    vendor_profile ||--o{ permit : "holds"
    slot ||--o{ permit : "occupied by"
    allocation_window ||--o| draw_log : "recorded in"
    vendor_profile ||--o{ violations : "cited for"
    vendor_profile ||--o{ complaints : "files"
```

*(Note: `audit_log` stores append-only status transitions across entities by convention; `permit_naive` is retained from the original P1 schema.)*

### Initialization Order (`deploy/cloud-sql/`)
Run strictly **without `--force`**, stopping on the first error:
1. `01_schema.sql` — Base P1 tables (`CREATE TABLE IF NOT EXISTS`).
2. `02_migration_001_hybrid_allocation.sql` — `application.preferred_zone_id` FK & `zone_allowed_category` table.
3. `03_migration_002_web_integration.sql` — `users` phone/enabled/nullable-email, `user_role_assignments`, `vendor_profile` verification fields, `vendor_vouches`, `violations`, `complaints`, zone metadata.
4. `04_migration_003_permit_verification_token.sql` — `permit.verification_token_hash CHAR(64)`, `token_issued_at`, unique index `uq_permit_token_hash`.
5. `05_seed_bengaluru_demo.sql` — Zones 1–6 (40 slots, Zone 4 restricted), `zone_neighbor`, `zone_allowed_category` (Zones 1–3, 5 & 6), `allocation_window` #1 (`OPEN`). Zero users/permits.
6. `06_seed_slot_demand_72.sql` — 72 synthetic `slot_demand` rows (`model_version = rf-synth-v1`).

### Three-Database Local Isolation
| Database | Purpose | Automated Tests |
|---|---|---|
| `svp` | Local dev/app database | **Never** |
| `svp_test` | Preserved Bengaluru demo database | **Never** |
| `svp_ci_test` | Disposable CI integration-test database | **Only allowed target** (`TestDbGuard` & `MySqlCiTestDatabaseGuard`) |

---

## Key Application Routes & Endpoints

VendorSpot is a **server-side rendered Spring MVC application** (no Swagger/OpenAPI REST specification is configured). Below are the key verified routes:

| Method | Route | Access | Purpose |
|---|---|---|---|
| `GET` | `/health` | Public | JSON healthcheck (`{"status":"ok"}`) |
| `GET` | `/`, `/zones`, `/zones/map` | Public | Home portal, zone directory, interactive map & AI insights |
| `GET/POST` | `/register`, `/register/step/{1..5}` | Public | 5-step vendor registration wizard |
| `GET` | `/login` (`POST /logout`) | Public / Auth | Authentication entry & sign-out |
| `GET` | `/verify/p/{token}` | Public | Secure token-based QR permit verification |
| `GET` | `/verify` | Public | Returns clean HTTP `404` (`Verification Token Required`) |
| `GET` | `/verify/{vendorCode}` | Staff / Owner | Legacy vendor verification (returns `INVALID_TOKEN` if unauth) |
| `GET` | `/vendor/dashboard`, `/vendor/applications`, `/vendor/permit` | `VENDOR` | Dashboard, application history, active permit view |
| `GET/POST` | `/vendor/apply`, `/vendor/vouch`, `/vendor/complaints` | `VENDOR` | Apply with ranked preferences, peer vouch, file complaint |
| `GET` | `/permits/certificate/{vendorCode}` | Owner / Staff | Streams PDF certificate for `ACTIVE` non-expired permit |
| `GET/POST` | `/inspector/dashboard`, `/inspector/verification` | `INSPECTOR` / `ADMIN` | Field checks, violations, verification review queue |
| `GET/POST` | `/assisted/register`, `/assisted/step/{1..5}` | Staff / `VOLUNTEER` | Assisted vendor onboarding |
| `GET` | `/admin/dashboard`, `/admin/applications`, `/admin/permits`, `/admin/reports`, `/admin/violations`, `/admin/complaints` | `ADMIN` | Admin operations & analytics |
| `POST` | `/admin/draw`, `/admin/applications/{id}/{approve\|reject\|override}` | `ADMIN` | Execute P1 draw & review `SELECTED` allocations |

---

## Local Installation & Setup

### Prerequisites
- **JDK 17+**
- **Apache Maven 3.9+**
- **MySQL 8.0+ / 9.x** *(for `mysql-test` / `mysql` profiles and MySQL CI tests)*
- **Python 3.12+** *(optional, only for regenerating `ml/` synthetic exports)*
- **Docker Desktop** *(optional, for local container builds)*

### 1. Clone the Repository
```powershell
git clone https://github.com/Nrupatungakj-kj/VendorSpot.git
cd VendorSpot
```

### 2. Option A — Quick Local Run (H2 In-Memory `dev` Profile)
```powershell
mvn -pl svp-web spring-boot:run
```
Visit `http://localhost:8080`. Sample development records are seeded automatically by `DevDataInitializer`.

### 3. Option B — Isolated MySQL Setup (`mysql-test`)
1. Create a fresh empty MySQL database named **`svp_ci_test`**.
2. Execute `deploy/cloud-sql/01_schema.sql` through `06_seed_slot_demand_72.sql` in order without `--force`.
3. Copy `svp-core/src/main/resources/db.properties.example` to `svp-core/src/test/resources/db.properties` and point it strictly to `svp_ci_test`. *(Ignored by Git — never commit real passwords.)*
4. Set environment variables in PowerShell (use placeholders, never commit):

```powershell
$env:SPRING_PROFILES_ACTIVE = "mysql-test"
$env:SVP_CI_DB_URL = "jdbc:mysql://localhost:3306/svp_ci_test?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata"
$env:SVP_CI_DB_USERNAME = "<DB_USERNAME>"
$env:SVP_CI_DB_PASSWORD = "<DB_PASSWORD>"
$env:APP_PERMIT_TOKEN_SECRET = "<RANDOM_BASE64_SECRET>"
mvn -pl svp-web spring-boot:run
```

### 4. Optional — Regenerate Synthetic ML Artifacts
```powershell
cd ml
py generate_synthetic_data.py
py train_demand_model.py
py predict_opportunity.py --zone-id 5 --area-type MARKET --shift EVENING --day-of-week SAT --category "Food & beverages" --active-vendors 2 --pending-applications 1 --available-slots 4
```

### 5. Production Environment Variables (Placeholders Only)
| Variable | Required In | Description / Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | All | `dev` (default), `mysql-test`, `mysql`, `prod` |
| `PORT` | Cloud | HTTP bind port (default `8080`) |
| `SVP_DB_URL`, `SVP_DB_USERNAME`, `SVP_DB_PASSWORD` | `mysql` | Production MySQL JDBC URL and credentials |
| `SVP_DB_POOL_MAX`, `SVP_DB_POOL_MIN_IDLE`, `SVP_DB_POOL_IDLE_TIMEOUT_MS` | `mysql` | HikariCP tuning (defaults: `5`, `0`, `60000`) |
| `APP_PERMIT_TOKEN_SECRET` | `mysql` | Persistent HMAC secret for QR tokens (**back up securely**) |
| `APP_PUBLIC_BASE_URL` | `mysql` | Public HTTPS origin embedded in QR codes |
| `APP_AI_CATEGORY_DEMAND_EXPORT_PATH`, `APP_AI_SLOT_DEMAND_EXPORT_PATH` | `mysql` | Paths to JSON exports (bundled under `/app/ml/artifacts/` in Docker) |
| `APP_ADMIN_BOOTSTRAP_ENABLED`, `_EMAIL`, `_PASSWORD` | Fresh DB only | One-time first-admin bootstrap (disable & remove password after first login) |

---

## Testing & Verification

### Automated Maven Test Suite (`svp_ci_test`)
With `SVP_CI_DB_URL`, `SVP_CI_DB_USERNAME`, and `SVP_CI_DB_PASSWORD` set to `svp_ci_test`:

```powershell
mvn test
```

*Without `SVP_CI_DB_PASSWORD`, the MySQL CI-gated `svp-web` tests skip safely via `@EnabledIfEnvironmentVariable`.*

| Suite / Module | Verified Result | Scope |
|---|---:|---|
| **`svp-core`** | **`39 / 39` passed** (`0` fail, `0` error, `0` skipped) | DAOs, eligibility, concurrency, seeded draw, waitlist, and `LocalMultiVendorAllocationScenarioTest` (8-vendor scenarios A–H) |
| **`svp-web`** | **`76 / 76` passed** (`0` fail, `0` error, `0` skipped) | `ProductionSafetyRegressionTest` (8 tests), `MySqlAllocationIntegrationTest`, `MySqlControllerIntegrationTest`, `MySqlAuthIntegrationTest`, `MySqlVerificationIntegrationTest`, `MySqlComplaintsAndViolationsIntegrationTest`, `MySqlDemandAndOpportunityIntegrationTest`, `MySqlPublicAndDashboardIntegrationTest`, `LegacySchedulingConfigTest`, `MysqlAdminBootstrapTest`, and H2 `VendorPermitSystemTests` |
| **Total** | **`115 / 115` passed** | `BUILD SUCCESS` on isolated local `svp_ci_test` |

### Manual & Browser Verification Summary
- **Isolated Local E2E Browser Verification (`http://127.0.0.1:8082`, `mysql-test` / `svp_ci_test`):** Passed approved vendor login → application history (`APPROVED`) → digital permit PDF (`application/pdf`, `39,741` bytes) → public QR verification (`/verify/p/{token}` → `VALID PERMIT`) → unapproved/waitlisted vendor denied (`403`/`400`) → admin `/admin/permits` cross-check (`0` console/network errors). Temporary local fixtures were cleaned up afterward. *(Local E2E only — not run as destructive production mutations.)*
- **Production Read-Only Smoke Test (`https://secure-growth-production-018abd82.up.railway.app`):** Verified `/health` (`200`), `/`, `/zones`, `/zones/map` (EN/KN/HI), `/login`, `/register/step/1`, `/verify` (`404`), `/verify/p/invalid-smoke-test-token`, `/admin/dashboard`, `/admin/reports` (`₹0`), `/inspector/dashboard` (`Fine Amount (INR / ₹)`), and safe warning redirects on guarded legacy routes (`/admin/zones`, `/admin/vendors`, `/admin/users`).

---

## Railway Deployment Architecture

```mermaid
flowchart LR
    U["Users (HTTPS)"] --> RW["Railway Web Service<br/>(Root /Dockerfile · 512 MB tuned<br/>Healthcheck: /health)"]
    RW -->|"Private Network<br/>(SVP_DB_URL)"| DB[("Railway MySQL Service<br/>(Public networking disabled)")]
    DB --- VOL[("Persistent Volume<br/>(/var/lib/mysql)")]
```

- **Local Docker build:** `docker build -t vendorspot:local .`
- **Container tuning:** Non-root `appuser`, `eclipse-temurin:17-jre-alpine`, `-XX:+UseContainerSupport -XX:MaxRAMPercentage=55.0 -XX:+UseSerialGC -Xss256k`, `SPRING_PROFILES_ACTIVE=mysql`.
- **Runtime ML artifacts:** Only `category_demand_export.json` and `slot_demand_export.json` are copied into `/app/ml/artifacts/` (no Python, `.venv`, `.joblib`, or CSVs).
- **Backup guidance:** See [`deploy/cloud-sql/README.md`](deploy/cloud-sql/README.md) for `mysqldump`, restore, and `APP_PERMIT_TOKEN_SECRET` backup procedures.

---

## Security & Data Integrity

- **BCrypt password & PIN hashing** across all accounts.
- **Role-based authorization** at both URL (`SecurityConfig`) and method (`@PreAuthorize`) levels.
- **CSRF protection** enabled for state-changing browser forms (ignored only on `/h2-console/**` in `dev`).
- **Cryptographic QR verification tokens** (HMAC-SHA256 derivation; only SHA-256 hash stored in `permit.verification_token_hash`).
- **Sanitized production error responses** (`GlobalExceptionHandler` + `server.error.include-*=never/false`) ensuring SQL statements, table/column names, and stack traces never leak in HTML or JSON responses.
- **Fail-fast CI database guards** (`TestDbGuard` and `MySqlCiTestDatabaseGuard`) abort any MySQL integration test whose live `SELECT DATABASE()` is not exactly `svp_ci_test`.
- **Append-only audit logging** (`audit_log`) for registrations, verifications, vouches, draw outcomes, approvals, rejections, overrides, and permit activations.

---

## Limitations & Roadmap

### Current Limitations
1. **Guarded legacy JPA admin routes in MySQL mode:** `/admin/zones/**`, `/admin/vendors/**`, and `/admin/users/**` redirect to `/admin/dashboard` with a warning banner in MySQL mode (H2 `dev` mode intact) because those handlers still reference legacy Hibernate entities.
2. **Synthetic AI/ML dataset:** Predictions reflect simulated scenarios (`rf-synth-v1`), not real-world Bengaluru footfall or sales data.
3. **Global vendor permit uniqueness:** `uq_vendor_once` restricts a vendor to one `RESERVED`/`ACTIVE` permit globally regardless of date/shift overlap, while `AllocationScorer` evaluates date/shift overlap.
4. **Single-admin bootstrap:** `MysqlAdminBootstrapRunner` creates only the initial `ADMIN` when no admin exists yet.
5. **UX clarity before draw:** The `Actions` column on `/admin/applications` is blank for `SUBMITTED` rows until `Execute P1 Draw` marks them `SELECTED`.
6. **PWA offline scope:** Only previously visited public routes (`/`, `/zones`, `/zones/map`) are cached offline; authenticated routes stay network-only.

### Planned Improvements
- Migrate `/admin/zones/**`, `/admin/vendors/**`, and `/admin/users/**` to native JDBC (including safe multi-admin role management).
- Replace or calibrate synthetic ML data with anonymized municipal footfall and permit outcome datasets.
- Add a muted *"Awaiting P1 draw"* hint in the `Actions` column of `/admin/applications` for `SUBMITTED` rows.
- Capture and add live UI screenshots under `docs/screenshots/`.
- Add GitHub Actions CI running `mvn test` against an ephemeral MySQL service container.

---

## Project Structure

```text
VendorSpot/
├── .dockerignore
├── .gitignore
├── AGENTS.md                        # AI coding-agent rules & safety constraints
├── Dockerfile                       # Multi-stage Java 17 Maven build + Alpine JRE runtime
├── pom.xml                          # Aggregator POM (svp-core, svp-web)
├── README.md                        # This documentation
├── deploy/
│   └── cloud-sql/                   # Ordered MySQL 8/9 scripts (01–06) + recovery guide
├── docs/                            # CONTRACT.md, NOTES.md, TASKS.md, HANDOVER.pdf
├── ml/                              # Offline Python synthetic simulator, trainer & exporter
│   ├── artifacts/                   # Runtime JSON exports (slot & category demand)
│   ├── DATA_DICTIONARY.md
│   ├── evaluation_report.md
│   └── README.md
├── svp-core/                        # P1 plain-JDBC backend library
│   ├── sql/                         # Local schemas, seeds & migrations
│   └── src/{main,test}/java/com/svp/
└── svp-web/                         # Spring Boot 3.3.5 web app
    └── src/main/
        ├── java/com/municipality/vendorpermit/
        │   ├── config/              # Security, DataSource bridge, scheduling, bootstrap
        │   ├── controller/          # MVC controllers (Home, Registration, Vendor, Admin, Inspector, File)
        │   ├── dto/ & entity/       # Forms, DTOs & legacy H2 JPA entities
        │   ├── exception/           # Sanitized GlobalExceptionHandler
        │   ├── security/            # JdbcUserDetailsService & CustomUserDetails
        │   └── service/             # JDBC allocation, verification, vouch, opportunity, PDF/QR
        └── resources/
            ├── messages*.properties # English, Kannada & Hindi i18n bundles
            ├── static/              # CSS, JS, PWA manifest/SW & icons
            └── templates/           # Thymeleaf views & shared fragments
```

---

## Contribution, License & Acknowledgements

- **Contributors:** Built collaboratively as a four-part academic project (`P1` core database/allocation engine, `P2` vendor workflows, `P3` admin/auth operations, `P4` AI/ML demand estimation & integration).
- **License:** No `LICENSE` file is currently present in this repository. All rights are retained by the repository owners until an explicit license is added.
- **Map Attribution:** Interactive maps use [Leaflet](https://leafletjs.com/) and OpenStreetMap tile data.
