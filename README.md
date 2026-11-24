# VendorSpot — Street Vendor Spot Permit & Micro-Zone Allocation System

## 1. Project Overview

VendorSpot is a Java-based Street Vendor Spot Permit and Micro-Zone Allocation System developed as a college PBL project for Java and J2EE.

The system is designed to help manage street vendor applications, allocate vending slots fairly, maintain waiting lists and manage permits.

The project combines database-enforced allocation rules, a suitability-based allocation algorithm, seeded random tie-breaking, transaction management and audit logging.

The complete project is developed collaboratively by four team members.

## 2. Team Responsibilities

| Member | Responsibility |
|---|---|
| P1 | Database, backend, models, DAOs, allocation algorithm, waitlist, permits and audit logging |
| P2 | Vendor pages and application interface |
| P3 | Admin pages, authentication and management |
| P4 | AI implementation, integration and testing |

All team members may inspect the complete repository. These responsibilities define ownership, not restrictions on code visibility.

## 3. Technology Stack

| Technology | Purpose |
|---|---|
| Java 17 | Backend programming |
| Maven | Build and dependency management |
| MySQL 8 | Relational database |
| JDBC | Database connectivity |
| JSP and Servlets | Web application |
| Apache Tomcat 10.1 | Application server |
| Bootstrap 5 | Frontend styling |
| HikariCP | Database connection pooling in the wider application plan |
| BCrypt | Password hashing |
| Python / scikit-learn | AI component |
| Google Colab | AI development |
| JUnit 5 | Automated testing |
| Git / GitHub | Version control and collaboration |

The current P1 core is a Maven JAR project using plain JDBC. Web application integration is part of the wider team project.

## 4. Project Architecture

The backend follows a layered architecture.

```text
VendorSpot
│
├── Model Layer
│   └── Represents application data
│
├── DAO Layer
│   └── Handles database operations
│
├── Service Layer
│   └── Implements business logic
│
├── Utility Layer
│   └── Database connection and shared utilities
│
└── Demo and Test Layer
    └── Demonstrations and automated tests
```

### Java package structure

| Package | Responsibility |
|---|---|
| `com.svp.model` | Models and records |
| `com.svp.dao` | Database access objects |
| `com.svp.service` | Business logic and transaction handling |
| `com.svp.util` | Database connection and utilities |
| `com.svp.demo` | Demonstration programs |

### Main backend components

**Models**
- Vendor
- Permit
- Window
- DrawApp
- Choice
- SlotView
- WaitRow
- DrawResult
- EligibilityResult
- ApplicationSubmissionResult
- Shift

**DAOs**
- ApplicationDao
- AuditDao
- DrawLogDao
- PermitDao
- SlotDao
- VendorDao
- WaitlistDao
- WindowDao
- ZoneCategoryDao

**Services**
- ApplicationService
- EligibilityService
- AllocationScorer
- DrawService
- PermitService
- WaitlistService
- SlotService
- AuditService

Refer to `docs/CONTRACT.md` for the detailed technical contract and method responsibilities.

## 5. Backend Functionality

The current P1 backend implements the following functionality.

### 5.1 Slot availability

- Retrieves slots by zone and shift.
- Identifies free and occupied slots.
- Retrieves demand-level information.

### 5.2 Application submission

- Validates vendor eligibility.
- Checks allocation-window status.
- Prevents duplicate applications.
- Stores preferred-zone information.
- Stores ranked slot and shift preferences.
- Records application submission in the audit log.

### 5.3 Eligibility validation

The backend checks:
- Whether the vendor exists.
- Whether vendor verification is complete.
- Whether the vendor has a valid category.
- Whether the allocation window exists.
- Whether the allocation window is open.
- Whether the vendor has already applied.

### 5.4 Hybrid allocation algorithm

The current allocation algorithm combines suitability scoring and seeded random tie-breaking.

| Criterion | Points |
|---|---:|
| Category matches slot | 40 |
| Preferred zone matches | 20 |
| No schedule conflict | 15 |
| Application order | 0–15 |
| Verified vendor | 10 |
| **Maximum** | **100** |

Application-order scoring:

`15 × (N - r) / (N - 1)`

Where:
- N is the number of eligible category-compatible applications.
- r is the application's submission rank, starting from 1.
- If N = 1, the application receives 15 points.

Allocation sequence:

1. Validate eligibility.
2. Identify category-compatible preferences.
3. Calculate suitability scores.
4. Rank applications by descending score.
5. Randomize equal-score groups using a recorded seed.
6. Attempt choices in the vendor's submitted preference order.
7. Reserve the first available compatible slot.
8. Add unsuccessful eligible applications to the appropriate waitlist.

Existing-vendor status is not an allocation priority in the current implementation.

### 5.5 Permit management

The backend supports:
- Slot reservation.
- Permit retrieval.
- Permit status updates.
- Cancellation.
- Expiry.
- Revocation.
- Waitlist promotion following permit release.

### 5.6 Waitlist management

- Maintains waiting applications by allocation window, zone and shift.
- Retrieves the next waiting application.
- Attempts promotion when a slot becomes available.
- Updates application and waitlist statuses.
- Records promotion decisions in the audit log.

### 5.7 Audit logging

Status changes and important allocation decisions are recorded with relevant reasons.

Audit records are append-only by application design.

## 6. Database Design and Safety

The project uses MySQL 8.

Two separate databases are used:

| Database | Purpose |
|---|---|
| `svp` | Development/application database |
| `svp_test` | Integration testing |

### Important database rules

The permit table enforces critical occupancy rules using database constraints.

These constraints prevent:
- More than one active/reserved holder for the same slot and shift.
- A vendor from holding multiple active/reserved permits.

The database is the final authority for permit reservation. Java-only availability checks must not replace these constraints.

### SQL directory

| File | Purpose |
|---|---|
| `sql/schema.sql` | Main database schema |
| `sql/seed.sql` | Main sample data |
| `sql/migrations/001_hybrid_allocation.sql` | Preferred-zone and category-compatibility migration |
| `sql/schema_test.sql` | Test database schema |
| `sql/seed_test.sql` | Test database sample data |
| `sql/migrations/001_hybrid_allocation_test.sql` | Test database migration |

### Database safety warning

**The schema scripts are destructive.**

- `schema.sql` drops and recreates tables in the `svp` database.
- `schema_test.sql` drops and recreates tables in the `svp_test` database.
- Never execute either script without understanding which database is selected.
- Do not run the production migration repeatedly. It is intended to be applied once.
- The test migration has already been applied to the existing `svp_test` database.

Never reset a database containing data that must be preserved.

## 7. Development Environment Setup

### Prerequisites

Install:

1. JDK 17 or later.
2. Apache Maven.
3. MySQL Server 8.
4. MySQL Workbench (optional but recommended).
5. Git.
6. An IDE or code editor such as IntelliJ IDEA or VS Code.
7. Antigravity if using an AI coding agent.

Verify the installations:

```powershell
java -version
mvn -version
mysql --version
```

### Clone the repository

```powershell
git clone <GITHUB_REPOSITORY_URL>
cd svp-core
```

Replace the repository URL with the actual GitHub repository URL.

### Configure the database connection

Copy:

`src/main/resources/db.properties.example`

to:

`src/main/resources/db.properties`

Configure the MySQL URL, username and password locally.

Never commit the real `db.properties` file.

The integration-test configuration belongs in:

`src/test/resources/db.properties`

It must point to `svp_test`, never `svp`.

Both configuration files are excluded by `.gitignore`.

### Database setup for a fresh development environment

For a fresh database only:

1. Create the `svp` schema by running `sql/schema.sql`.
2. Load sample data using `sql/seed.sql`.
3. Apply `sql/migrations/001_hybrid_allocation.sql` once.
4. Verify the expected tables and migration objects.

**Do not follow these reset instructions on an existing database containing data you need.**

### Test database setup

For a fresh test database:

1. Configure test database credentials in `src/test/resources/db.properties`.
2. Run `sql/schema_test.sql`.
3. Run `sql/seed_test.sql`.
4. Apply `sql/migrations/001_hybrid_allocation_test.sql` once.
5. Run the Maven test suite.

The test schema and migration are destructive or one-time operations. Do not repeat them against an existing test database unless you intentionally want to reset it.

## 8. Build and Test

Open a terminal at the Maven project root.

### Compile

```powershell
mvn clean compile
```

### Run all automated tests

```powershell
mvn clean test
```

### Run individual tests

Example:

```powershell
mvn "-Dtest=DrawServiceIntegrationTest" test
```

The integration tests require a correctly configured `svp_test` database.

### Latest recorded test result

The full backend test suite was successfully executed on 24 November 2026.

| Result | Count |
|---|---:|
| Tests run | 32 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Build | SUCCESS |

This is a recorded test result, not a guarantee that future code changes will pass. Run the tests again after modifications.

## 9. Git and Security

The following local files must never be committed:

- `src/main/resources/db.properties`
- `src/test/resources/db.properties`
- Database passwords.
- Private keys or access tokens.
- Other personal credentials.

The repository `.gitignore` excludes local database configuration and generated build output.

Before committing:

```powershell
git status --short
```

Review the changed files before staging.

Do not commit or push changes without reviewing them.

## 10. Antigravity Instructions

Before making changes, the AI coding agent must read:

`AGENTS.md`

The agent is permitted to inspect the entire project, including:
- Java source files.
- SQL files.
- Test classes.
- Reference implementations.
- Documentation.
- Maven configuration.
- Existing Git changes.

The agent must:
- Understand related dependencies before changing code.
- Explain proposed changes.
- Preserve existing architecture and contracts.
- Avoid unnecessary refactoring.
- Never expose secrets.
- Never execute destructive SQL without explicit approval.
- Run relevant tests after implementation.
- Report actual test results.

Full project visibility does not mean unrestricted permission to modify or delete project data.

## 11. Known Implementation Considerations

The following points should be understood during integration and further development:

1. The database-level vendor permit uniqueness constraint currently prevents a vendor from holding multiple active/reserved permits globally, regardless of dates or shifts. The scorer's schedule-conflict check is based on overlapping dates and the same shift. This distinction should be reviewed with the team before changing either rule.
2. Draw-log order records the category-compatible ranked applications. Applications with no valid category-compatible preference are marked ineligible separately.
3. Audit logging is append-only by DAO/application convention. It is not currently guaranteed by separate database permissions or triggers.
4. `ApplicationDao.findForDraw()` loads choices per application. This is a possible future performance optimization, not a currently established correctness defect.
5. Frontend, admin and AI integration must be verified with the complete team. Passing P1 backend tests does not by itself prove the entire web application is integrated.

## 12. Project Documentation

| File | Purpose |
|---|---|
| `README.md` | Project overview and setup |
| `AGENTS.md` | AI coding-agent rules |
| `docs/TASKS.md` | Remaining work and completion checklist |
| `docs/CONTRACT.md` | Backend technical contract |
| `docs/NOTES.md` | Learning and implementation notes |
| `docs/HANDOVER.pdf` | Teammate handover guide |

Refer to these documents before making significant project changes.

---

**Project status:** P1 backend core has a recorded successful 32-test run. Complete team integration, web application verification, final documentation and submission preparation remain separate project milestones.