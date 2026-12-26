# Street Vendor Microzone & Permit Management System

A full-stack, accessible, database-driven municipal governance web application built with **Java 17 + Spring Boot 3 + Thymeleaf + HTML5/CSS3**, with **exactly one minimal JavaScript file** (`src/main/resources/static/js/geolocate.js`) used solely for optional browser location detection.

## Key Features
- **Accessible 5-Step Vendor Registration:**
  1. Full Name + optional Government ID (*"No ID? No problem."*)
  2. Mobile Number + 4-digit PIN (also used to sign in!)
  3. Selfie / Owner Photo stored in database (`BLOB`/`BYTEA`, works on ephemeral cloud disks)
  4. Big picture/emoji category buttons (Vegetables, Fruits, Tea & Snacks, Clothes, Flowers, Other)
  5. GPS "Detect my location" (`geolocate.js`) + Area/Ward & Landmark dropdown fallback
- **Multilingual UI (English / Hindi / Kannada):** Switch languages via header toggle (`?lang=en`, `?lang=hi`, `?lang=kn`).
- **Verification Tiers:** `Unverified`, `Vouched` (2 registered vendors vouch for a peer), and `Field-verified` (assisted registration by `INSPECTOR` or `VOLUNTEER`).
- **Location & Maps:** Pure HTML OpenStreetMap `<iframe>` embeds on `/zones/map`, `/vendor/permit`, and `/verify/{vendorId}`. Admins can type zone coordinates or paste a Google Maps URL (parsed in Java).
- **Bilingual Printable Stall Certificate (PDF) & QR Verification:** On-the-fly A4 PDF via Apache PDFBox + bundled Noto Sans / Devanagari / Kannada fonts + ZXing QR code pointing to `/verify/{vendorCode}`.
- **Admin User & Role Management:** Search users and promote/demote roles (`VENDOR`, `VOLUNTEER`, `INSPECTOR`, `ADMIN`) with last-admin protection.

---

## Local Run Steps (`dev` profile with H2)

Prerequisites: **Java 17 (JDK)** and **Maven 3.9+**.

```bash
cd street-vendor-permit-system
mvn spring-boot:run
```

Open in your browser:
- **Portal:** `http://localhost:8080`
- **Zones Map:** `http://localhost:8080/zones/map`
- **H2 Console (`dev` only):** `http://localhost:8080/h2-console` (JDBC URL: `jdbc:h2:mem:vendor_permit_db`, User: `sa`, Password: empty)

Run automated tests:
```bash
mvn test
```

### Seeded Demo Accounts (`dev` profile only)
| Role | Identifier (Email or Mobile) | Password / PIN | Notes |
|---|---|---|---|
| **Admin** | `admin@municipality.gov` | `Admin@123` | Full governance, zones, users, reports |
| **Inspector** | `inspector@municipality.gov` | `Inspector@123` | Permit verify, violations, assisted registration |
| **Volunteer** | `volunteer@municipality.gov` | `Volunteer@123` | Assisted field-verified registration |
| **Vendor (Active)** | `9811100011` or `ravi.sharma@vendor.com` | `1234` | `VND-2026-10001`, Permit `SVP-2026-100001` |
| **Vendor (Expiring Soon)** | `9811100022` or `meena.patel@vendor.com` | `1234` | `VND-2026-10002`, Permit `SVP-2026-100002` |
| **Vendor (Waitlisted)** | `9811100033` | `1234` | `VND-2026-10003`, Waitlist #1 in `MZ-A` |

*(In `prod` profile, no demo accounts or demo passwords are created.)*

---

## Environment Variables (`prod` profile)

| Variable | Required | Default | Description |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Yes (prod) | `dev` | Set to `prod` for PostgreSQL & production settings |
| `PORT` | No | `8080` | HTTP port bound by Tomcat (Render sets automatically) |
| `SPRING_DATASOURCE_URL` | Yes (or PG*) | `jdbc:postgresql://${PGHOST}:${PGPORT}/${PGDATABASE}` | JDBC PostgreSQL URL, e.g. `jdbc:postgresql://host:5432/vendor_permit_db` |
| `SPRING_DATASOURCE_USERNAME` | Yes | `postgres` | PostgreSQL username |
| `SPRING_DATASOURCE_PASSWORD` | Yes | *(empty)* | PostgreSQL password |
| `ADMIN_EMAIL` | First boot | *(empty)* | Initial `ADMIN` email created on first prod startup |
| `ADMIN_PASSWORD` | First boot | *(empty)* | Initial `ADMIN` password (BCrypt-hashed on startup) |
| `APP_PUBLIC_BASE_URL` | Recommended | *(derived from request)* | Public HTTPS URL (e.g. `https://street-vendor-permit-system.onrender.com`) used inside PDF QR codes |
| `APP_ISSUING_AUTHORITY` | No | `Municipal Street Vending Authority` | Authority name printed on PDF certificates |

---

## Deploying to Render (Free Tier)

### Option A: One-Click Blueprint (`render.yaml`)
1. Initialize a Git repo, commit the project, and push it to GitHub.
2. Log in to **Render** (`https://dashboard.render.com`), click **New + -> Blueprint**.
3. Connect your GitHub repository containing `render.yaml`.
4. When prompted for `sync: false` variables, enter:
   - `ADMIN_EMAIL` (your admin email)
   - `ADMIN_PASSWORD` (strong password for initial admin)
   - `APP_PUBLIC_BASE_URL` (after first deploy, set to your `https://<service>.onrender.com` URL)
5. Click **Apply** — Render provisions the free PostgreSQL database and builds/deploys the Docker web service automatically.

### Option B: Manual Web Service + PostgreSQL
1. In Render, create a **PostgreSQL** instance (Free tier) and copy its **Internal Database URL** host, port, database name, username, and password.
2. Create a **New Web Service** from your GitHub repo with **Runtime: Docker** (`Dockerfile`).
3. Add environment variables: `SPRING_PROFILES_ACTIVE=prod`, `SPRING_DATASOURCE_URL=jdbc:postgresql://<INTERNAL_HOST>:<PORT>/<DATABASE>`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`.
4. Deploy and open your live Render URL.
