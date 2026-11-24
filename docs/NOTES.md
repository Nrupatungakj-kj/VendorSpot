# VendorSpot — Technical Notes

## 1. Project Overview

VendorSpot is a Street Vendor Spot Permit and Micro-Zone Allocation System. It manages vendor applications, zone preferences, slot allocation, permits and waitlists.

The P1 backend is implemented in Java 17 using Maven, JDBC and MySQL 8.

## 2. Backend Architecture

The backend follows a layered structure:

- **Model:** Represents application data and domain objects.
- **DAO:** Handles database operations using JDBC.
- **Service:** Implements business rules and coordinates database operations.
- **Util:** Contains shared utilities, including database connectivity.

Package root: `com.svp`

## 3. Important Backend Services

| Service | Responsibility |
|---|---|
| `ApplicationService` | Validates and submits vendor applications |
| `EligibilityService` | Checks whether a vendor can apply |
| `DrawService` | Scores applications and allocates available slots |
| `PermitService` | Releases permits and handles related waitlist promotion |
| `WaitlistService` | Manages waiting vendors and slot promotion |
| `SlotService` | Retrieves available slot information |
| `AuditService` | Records important system actions |

## 4. Important Methods

### Application submission

`ApplicationService.submit(int vendorId, int windowId, Integer preferredZoneId, List<Choice> choices)`

- Checks application eligibility.
- Validates the application.
- Saves the application and its choices.
- Records the relevant audit event.
- Returns an `ApplicationSubmissionResult`.

### Eligibility validation

`EligibilityService.check(Connection c, int vendorId, int windowId)`

- Checks vendor details and verification.
- Checks the application window.
- Checks duplicate applications.
- Returns an `EligibilityResult`.

The caller supplies the database connection.

### Allocation draw

`DrawService.runDraw(int windowId, Integer adminId, Long seedOrNull)`

- Locks the application window.
- Retrieves eligible applications.
- Calculates suitability scores.
- Ranks applications.
- Attempts slot allocation.
- Adds unsuccessful eligible applications to the waitlist.
- Records the draw result and audit information.

The method manages its own transaction.

### Permit release

`PermitService.releasePermit(long permitId, String newStatus, Integer adminId)`

- Locks the permit.
- Validates its current status.
- Updates the permit status.
- Records the audit event.
- Attempts waitlist promotion when applicable.

The method manages its own transaction.

### Waitlist promotion

`WaitlistService.promoteForSlot(int windowId, int slotId, Shift shift, Integer adminId)`

- Checks the relevant waitlist.
- Attempts to promote the next eligible waiting vendor.
- Updates the waitlist, application and audit records when promotion succeeds.

The service also provides a connection-based overload for use inside an existing transaction.

## 5. Allocation Scoring

The current allocation algorithm uses a 100-point suitability score:

| Criterion | Points |
|---|---:|
| Category match | 40 |
| Preferred zone | 20 |
| No schedule conflict | 15 |
| Application order | 0–15 |
| Verified vendor | 10 |
| **Total** | **100** |

Application-order score:

`15 × (N − r) / (N − 1)`

Where:
- `N` = number of applications considered.
- `r` = application's position in application order.

When there is only one application, its application-order score is 15.

Equal scores are resolved using a seeded random tie-break when a seed is supplied.

## 6. Database and Transaction Notes

- Database: MySQL 8.
- Main database: `svp`.
- Test database: `svp_test`.
- JDBC connection utility: `com.svp.util.Db`.
- Test configuration: `src/test/resources/db.properties`.
- Main configuration: `src/main/resources/db.properties`.

Important:
- Never commit database credentials.
- Never run destructive schema scripts against the main database without explicit approval.
- Use the test database for integration testing.
- Transactional operations should commit all related changes together or roll them back on failure.

## 7. Testing

Run the complete test suite from the project root:

`mvn clean test`

Latest verified P1 result:
- 32 tests executed.
- 0 failures.
- 0 errors.
- Build successful.

This result verifies the P1 backend tests, not the complete integrated application.

## 8. Integration Guidance

- P2 and P3 should normally call the service layer rather than directly using DAOs.
- `ApplicationService` is the application-submission entry point.
- `SlotService` provides slot availability information.
- `DrawService` handles the allocation draw.
- `PermitService` handles permit release.
- `WaitlistService` handles waitlist promotion.
- Confirm the exact method signatures in `docs/CONTRACT.md` before integration.

## 9. Important Project Files

- `pom.xml` — Maven dependencies and build configuration.
- `AGENTS.md` — Instructions for contributors and AI coding agents.
- `README.md` — Project overview and setup.
- `docs/CONTRACT.md` — Detailed backend contract.
- `docs/TASKS.md` — Project task tracker.
- `sql/` — Database schema, seed and migration scripts.
- `src/main/java/` — Main Java source code.
- `src/test/java/` — Integration tests.

## 10. Current Project Status

The P1 backend has been implemented and its latest recorded Maven test run passed.

P2, P3, P4 and full application integration must be verified separately before declaring the complete project finished.