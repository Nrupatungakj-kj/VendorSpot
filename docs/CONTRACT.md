# VendorSpot — Complete Backend Technical Contract

**Project:** Street Vendor Spot Permit & Micro-Zone Allocation System
**Module:** P1 Backend Core
**Language:** Java 17
**Database:** MySQL 8
**Build:** Maven
**Package root:** `com.svp`

---

## 1. Purpose

This document describes the complete P1 backend, its architecture, models, DAOs, services, database responsibilities, allocation algorithm, transaction handling and integration interfaces.

All team members and AI coding agents may inspect the entire project.

The service layer is the normal integration boundary for frontend components. DAOs are internal database-access components.

## 2. Team responsibilities

| Member | Responsibility |
|---|---|
| P1 | Database, models, DAOs, allocation, waitlist, permits and audit logging |
| P2 | Vendor pages and application interface |
| P3 | Admin pages, login and management |
| P4 | AI implementation, integration and testing |

These are ownership boundaries, not restrictions on project visibility.

## 3. Architecture

The project uses a layered Java architecture.

| Layer | Package | Responsibility |
|---|---|---|
| Model | `com.svp.model` | Data models and records |
| DAO | `com.svp.dao` | SQL and database access |
| Service | `com.svp.service` | Business logic and transactions |
| Utility | `com.svp.util` | Database connectivity and shared utilities |
| Demo | `com.svp.demo` | Demonstration programs |

The backend uses JDBC and MySQL. It does not use Spring Boot, Hibernate or Lombok.

## 4. Model layer

Package: `com.svp.model`

| Class | Responsibility |
|---|---|
| `ApplicationSubmissionResult` | Represents the outcome of application submission |
| `Choice` | Represents a selected slot and shift |
| `DrawApp` | Represents an application loaded for allocation |
| `DrawResult` | Represents the result of an allocation draw |
| `EligibilityResult` | Represents eligibility status and rejection information |
| `Permit` | Represents a permit record |
| `Shift` | Defines MORNING and EVENING shifts |
| `SlotView` | Represents slot availability and demand information |
| `Vendor` | Represents vendor information used by services |
| `WaitRow` | Represents a waitlist entry |
| `Window` | Represents an allocation window |

## 5. Service layer — integration interfaces

Package: `com.svp.service`

These are the principal service-level entry points.

### 5.1 SlotService

**Method:**

`SlotService.listSlots(Integer zoneId, Shift shift)`

**Return:** `List<SlotView>`

**Purpose:**
- Retrieves slots for a zone and shift.
- Reports free or occupied status.
- Includes demand-level information.

**Integration owner:** P2.

### 5.2 ApplicationService

**Method:**

`ApplicationService.submit(int vendorId, int windowId, Integer preferredZoneId, List<Choice> choices)`

**Return:** `ApplicationSubmissionResult`

**Throws:** `SQLException`

**Purpose:**
- Validates application eligibility.
- Requires at least one submitted preference.
- Stores the preferred zone.
- Stores ranked slot and shift choices.
- Creates an audit record.
- Performs submission and audit insertion in one transaction.

If eligibility fails, the service returns an unsuccessful submission result containing the eligibility information.

**Integration owner:** P2.

### 5.3 EligibilityService

**Method:**

`EligibilityService.check(Connection c, int vendorId, int windowId)`

**Return:** `EligibilityResult`

**Throws:** `SQLException`

**Purpose:**
- Checks whether the vendor exists.
- Checks vendor verification.
- Checks vendor category.
- Checks whether the allocation window exists.
- Checks whether the window is open.
- Checks for an existing application.

This method accepts an existing database connection. The caller owns the transaction.

It returns rejection reason codes such as:

- `VENDOR_NOT_FOUND`
- `VENDOR_NOT_VERIFIED`
- `INVALID_VENDOR_CATEGORY`
- `WINDOW_NOT_FOUND`
- `WINDOW_CLOSED`
- `DUPLICATE_APPLICATION`

### 5.4 DrawService

**Method:**

`DrawService.runDraw(int windowId, Integer adminId, Long seedOrNull)`

**Return:** `DrawResult`

**Throws:** `SQLException`

**Purpose:**
- Opens a database transaction.
- Locks the allocation window.
- Loads eligible submitted applications.
- Identifies category-compatible preferences.
- Calculates suitability scores.
- Ranks applications.
- Randomizes equal-score groups using a seed.
- Attempts slot reservations in submitted preference order.
- Adds unsuccessful eligible applications to the waitlist.
- Updates application statuses.
- Records draw seed and ranked order.
- Updates the allocation-window status.
- Writes audit records.
- Commits or rolls back the transaction.

If a seed is supplied, it is used for reproducible tie-breaking. If it is null, the service generates a seed.

**Integration owner:** P3.

### 5.5 WaitlistService

There are two overloads.

**A. Own-transaction overload**

`WaitlistService.promoteForSlot(int windowId, int slotId, Shift shift, Integer adminId)`

**Return:** `Optional<Long>`

**Throws:** `SQLException`

Opens and manages its own database transaction.

**B. Existing-transaction overload**

`WaitlistService.promoteForSlot(Connection c, int windowId, int slotId, Shift shift, Integer adminId)`

**Return:** `Optional<Long>`

**Throws:** `SQLException`

Uses the supplied connection. It does not commit or roll back. The calling service owns the transaction.

**Purpose of both overloads:**
- Finds the zone associated with the slot.
- Loads the relevant allocation window.
- Retrieves the next waiting applicant.
- Attempts to reserve the released slot.
- Updates waitlist and application statuses.
- Writes audit records.
- Returns the promoted application ID, or an empty result if no promotion occurs.

**Integration owner:** P3.

### 5.6 PermitService

**Method:**

`PermitService.releasePermit(long permitId, String newStatus, Integer adminId)`

**Return:** `Optional<Long>`

**Throws:** `SQLException`

**Purpose:**
- Retrieves and locks the permit.
- Allows release only from RESERVED or ACTIVE status.
- Accepts `CANCELLED`, `EXPIRED` or `REVOKED` as new statuses.
- Updates the permit status.
- Writes an audit record.
- Attempts waitlist promotion when the permit belongs to an allocation window.
- Commits the release and promotion together.

Manually created permits without an allocation window skip automatic waitlist promotion.

Invalid status values result in `IllegalArgumentException`. Missing permits and invalid current states also result in runtime exceptions.

**Integration owner:** P3.

### 5.7 AuditService

**Method:**

`AuditService.log(String entityType, long entityId, String oldStatus, String newStatus, Integer actorId, String reason)`

**Return:** `void`

**Throws:** `SQLException`

Opens its own database connection and inserts an audit record.

For operations already inside a transaction, internal services use `AuditDao.log(Connection, ...)` so the audit entry participates in the same transaction.

**Integration owner:** All relevant services and team members.

## 6. DAO layer — internal database access

Package: `com.svp.dao`

DAOs are internal components. Frontend code should normally call services instead.

| DAO | Responsibility |
|---|---|
| `ApplicationDao` | Creates applications, saves ranked choices, retrieves draw applications and updates application statuses |
| `AuditDao` | Inserts audit records |
| `DrawLogDao` | Stores draw seed and ranked application order |
| `HoldResult` | Represents permit reservation outcomes |
| `PermitDao` | Reserves permits, checks schedule conflicts, retrieves permits, updates permit statuses and checks occupancy |
| `SlotDao` | Retrieves slot availability and zone information |
| `VendorDao` | Retrieves vendor profiles and verification information |
| `WaitlistDao` | Adds waitlist entries, retrieves the next waiting entry and updates waitlist status |
| `WindowDao` | Retrieves, locks and updates allocation windows |
| `ZoneCategoryDao` | Checks allowed vendor categories for zones |

### DAO transaction rule

DAOs that accept a `Connection` use the caller's transaction.

They must not independently commit or roll back a transaction owned by a service.

## 7. Allocation algorithm

The current allocation method uses hybrid suitability scoring and seeded random tie-breaking.

### 7.1 Eligibility before ranking

Applications must:
- Belong to verified vendors.
- Have a valid category.
- Have at least one category-compatible preference.
- Belong to an open allocation window when submitted.

Applications without a valid category-compatible preference are marked ineligible for the draw.

### 7.2 Suitability score

| Criterion | Points |
|---|---:|
| Category matches slot | 40 |
| Preferred zone matches | 20 |
| No schedule conflict | 15 |
| Application order | 0–15 |
| Verified vendor | 10 |
| **Maximum** | **100** |

Application-order points:

`15 × (N - r) / (N - 1)`

Where:
- N = number of eligible category-compatible applications.
- r = submission rank, starting at 1.

If N = 1, the application receives 15 points.

Each application is ranked using its highest valid preference score.

### 7.3 Allocation sequence

1. Validate eligibility.
2. Identify category-compatible choices.
3. Calculate application scores.
4. Sort by descending score.
5. Shuffle equal-score groups using the seeded random generator.
6. Process applications in ranked order.
7. Attempt preferences in their submitted order.
8. Reserve the first available compatible slot.
9. Add unsuccessful eligible applications to the relevant waitlist.

Existing-vendor status is not an allocation priority in the current implementation.

### 7.4 Draw reproducibility

The draw seed and ranked application order are recorded in `draw_log`.

The order recorded represents category-compatible ranked applicants. Applications with no valid category-compatible preference are separately marked ineligible.

## 8. Permit reservation and database constraints

The database enforces critical permit occupancy rules.

The permit table uses generated occupancy information and unique constraints to prevent:

- Multiple active/reserved holders for the same slot and shift.
- A vendor from holding multiple active/reserved permits.

`PermitDao.holdSlot()` attempts the insert directly and interprets duplicate-key violations.

The database constraint is the final authority. Do not replace it with a Java-only availability check.

## 9. Waitlist and permit release

Waitlist queues are scoped by:
- Allocation window.
- Zone.
- Shift.

The next waiting entry is retrieved in queue order and locked for update.

Permit release and promotion are coordinated within one transaction when called through `PermitService.releasePermit()`.

If promotion fails due to a database error, the permit release and related audit changes must roll back.

## 10. Database and SQL files

The project uses two databases:

| Database | Purpose |
|---|---|
| `svp` | Development/application database |
| `svp_test` | Integration testing |

SQL files:

| File | Purpose |
|---|---|
| `sql/schema.sql` | Main schema |
| `sql/seed.sql` | Main sample data |
| `sql/migrations/001_hybrid_allocation.sql` | Preferred-zone and category-compatibility migration |
| `sql/schema_test.sql` | Test schema |
| `sql/seed_test.sql` | Test sample data |
| `sql/migrations/001_hybrid_allocation_test.sql` | Test migration |

**Safety:**
- `schema.sql` drops and recreates main database tables.
- `schema_test.sql` drops and recreates test database tables.
- Migrations are intended to be applied once.
- The test migration has already been applied to the current `svp_test` database.
- Never run destructive SQL without explicit approval.
- Never commit real `db.properties` files.

## 11. Transaction and audit rules

1. Multi-step business operations must be transactional.
2. Services own transactions when they open the connection and disable auto-commit.
3. Connection-aware service overloads participate in the caller's transaction.
4. Roll back on failure.
5. Audit records must be inserted as part of the business transaction when applicable.
6. Audit records are append-only by application design.

## 12. Known implementation considerations

These are important points for future integration and maintenance.

### 12.1 Vendor-wide permit uniqueness

The database-level `uq_vendor_once` constraint prevents a vendor from holding multiple active/reserved permits globally, regardless of dates or shifts.

`PermitDao.hasScheduleConflict()` checks overlapping dates and the same shift.

These are different rules. A vendor may receive schedule-conflict points during scoring and later be rejected by the global vendor uniqueness constraint.

Do not change either rule without confirming the intended PBL requirement.

### 12.2 Application DAO query pattern

`ApplicationDao.findForDraw()` retrieves choices per application. This is an N+1 query pattern and a possible future performance optimization.

It is not currently established as a correctness defect.

### 12.3 Audit enforcement

Audit logging is append-only by DAO and application convention. Separate database permissions or triggers do not currently provide technical enforcement.

### 12.4 Preferred zone

The preferred zone is stored separately from ranked slot choices. Category compatibility is checked during allocation.

## 13. Testing

Integration tests use `svp_test`.

Run the full test suite:

`mvn clean test`

Latest recorded successful run:

- Tests: 32
- Failures: 0
- Errors: 0
- Skipped: 0
- Build: SUCCESS

This result applies to the recorded run. Rerun tests after code changes.

Never run integration tests against `svp`.

## 14. Frontend integration guide

### P2 — Vendor interface

Use:
- `SlotService.listSlots(...)`
- `ApplicationService.submit(...)`

Do not insert application records directly through DAOs or SQL.

### P3 — Admin interface

Use:
- `DrawService.runDraw(...)`
- `PermitService.releasePermit(...)`
- `WaitlistService.promoteForSlot(...)` when the workflow requires direct promotion.

Do not bypass permit validation or database constraints.

### P4 — AI integration

P4 owns AI implementation and integration.

The current backend provides slot demand information through `SlotView`. AI integration must preserve existing contracts unless the team approves a change.

## 15. AI coding agent instructions

Read `AGENTS.md` before modifying the project.

The agent is allowed to inspect the entire repository, including:
- All source code.
- SQL and migrations.
- Tests.
- Reference files.
- Documentation.
- Maven configuration.
- Git history.

Full visibility does not authorize exposing secrets, deleting data, executing destructive SQL or committing changes without approval.

Before modifying code:
1. Inspect related source files and callers.
2. Explain the proposed change.
3. Identify affected team responsibilities.
4. Obtain approval for substantial changes.
5. Run relevant tests after implementation.

---

**Maintenance rule:** Whenever a service signature, database constraint, allocation rule or integration responsibility changes, update this document to match the actual implementation.