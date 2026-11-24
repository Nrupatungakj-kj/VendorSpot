# AGENTS.md — VendorSpot Project Instructions

## 1. Project identity

**Project:** Street Vendor Spot Permit & Micro-Zone Allocation System (VendorSpot)

**Purpose:** A Java-based system for managing street vendor applications, allocating vending slots, maintaining waitlists and managing permits.

This is a college PBL project for Java and J2EE.

The AI coding agent must understand the complete project before making significant changes.

## 2. Access and project visibility

The agent has permission to inspect and understand the entire project.

This includes:

- All Java source files.
- All model, DAO, service and utility classes.
- All SQL schema, seed and migration files.
- All test classes and test resources.
- README and documentation files.
- Existing reference implementations.
- Maven configuration and dependencies.
- Frontend and backend integration code.
- AI integration code and related resources.
- Existing project structure and Git history when useful.

Do not artificially restrict inspection to one package or one teammate's files.

The agent may read and explain any project file when it helps understand dependencies, diagnose problems or complete an approved task.

**Important:** Full project visibility does not authorize exposing passwords, database credentials, private keys or other secrets.

Never display, copy into documentation, commit or transmit actual credentials.

## 3. Team responsibilities

| Person | Responsibility |
|---|---|
| P1 | Database, models, DAOs, allocation algorithm, waitlist, permits and audit logging |
| P2 | Vendor pages and application interface |
| P3 | Admin pages, login and management |
| P4 | AI implementation, integration and testing |

These are ownership boundaries, not restrictions on project visibility.

The agent may inspect or explain another teammate's code when necessary.

Before changing another person's implementation, identify the affected owner and explain the impact.

## 4. Technology stack

The agreed project stack is:

- Java 17
- Maven
- MySQL 8
- JDBC
- JSP and Servlets
- Tomcat 10.1
- Bootstrap 5
- HikariCP
- BCrypt
- Python and scikit-learn for the AI component
- Google Colab for AI development
- JUnit for testing

Do not introduce Spring Boot, Hibernate, Lombok, React, REST architecture or additional frameworks unless the team explicitly approves the change.

Preserve the existing Maven structure and package organization.

## 5. Architecture

The backend follows a layered architecture.

- `com.svp.model` — data models and records.
- `com.svp.dao` — database access.
- `com.svp.service` — business logic and transaction management.
- `com.svp.util` — database and shared utilities.
- `com.svp.demo` — demonstration programs.

Inspect existing implementations before proposing new classes or methods.

Avoid duplicate functionality and unnecessary abstractions.

Keep the backend independent of frontend implementation details wherever possible.

## 6. Database safety rules

The project uses MySQL 8.

There are two important databases:

- `svp` — development/application database.
- `svp_test` — integration-test database.

The agent must distinguish them at all times.

### Mandatory rules

1. Never execute destructive SQL against `svp` without explicit approval.
2. Never run `sql/schema.sql` casually. It drops and recreates tables.
3. `sql/schema_test.sql` is destructive too, but targets `svp_test`.
4. Never run a migration repeatedly if it has already been applied.
5. Inspect SQL before executing it.
6. Never change production schema or database constraints without explaining the reason and obtaining approval.
7. Never assume that a test configuration points to the test database; verify it first.
8. Never delete audit history as ordinary test cleanup.
9. Never print or commit database passwords.

Real database configuration files:

- `src/main/resources/db.properties`
- `src/test/resources/db.properties`

These files must remain Git-ignored.

Use `.example` configuration files for documentation and onboarding.

## 7. Allocation algorithm

The current implementation uses hybrid suitability scoring and seeded random tie-breaking.

### Mandatory eligibility

Applicants must pass eligibility and category-compatibility checks before entering the ranked allocation process.

### Suitability score

| Criterion | Points |
|---|---:|
| Category matches slot | 40 |
| Preferred zone matches | 20 |
| No schedule conflict | 15 |
| Application order | 0–15 |
| Verified vendor | 10 |
| Maximum | 100 |

Application-order points:

`15 × (N - r) / (N - 1)`

Where N is the number of eligible category-compatible applicants and r is the application's submission rank, starting at 1.

If N = 1, award 15 points.

### Allocation sequence

1. Validate eligibility.
2. Identify category-compatible choices.
3. Calculate suitability scores.
4. Rank applications by descending score.
5. Randomize equal-score groups using the supplied seed.
6. Attempt choices in the vendor's submitted preference order.
7. Reserve the first available compatible slot.
8. Add unsuccessful eligible applicants to the appropriate waitlist.

Existing-vendor priority is not part of the current allocation algorithm.

Do not reintroduce it based on outdated starter documentation or demo assertions.

## 8. Database-enforced permit constraints

The database enforces critical permit occupancy rules.

The permit table uses generated occupancy information and unique constraints to prevent:

- Multiple active/reserved holders for the same slot and shift.
- A vendor from holding multiple active/reserved permits.

Never replace these rules with a Java-only availability check.

Permit reservation must use the database constraints as the final authority.

## 9. Transaction requirements

Multi-step operations must be transactional.

Important examples:

- Application submission.
- Allocation draw.
- Permit reservation.
- Permit release.
- Waitlist promotion.

Use:

- `setAutoCommit(false)`
- `commit()`
- `rollback()` on failure.

When a service accepts an existing `Connection`, preserve that transaction rather than opening an unrelated connection.

Permit release and waitlist promotion must succeed together or roll back together.

## 10. Audit logging

Audit records are append-only.

Only insert audit records through normal application operations.

Do not update or delete audit history as part of ordinary business operations or integration-test cleanup.

Status changes should have meaningful reason codes and explanations.

## 11. Coding rules

1. Use `PreparedStatement` for SQL involving values.
2. Never construct SQL using untrusted user input.
3. Use try-with-resources for JDBC resources.
4. Preserve database constraints.
5. Keep methods readable and appropriately sized.
6. Handle exceptions without silently swallowing failures.
7. Validate inputs at service boundaries.
8. Preserve existing method contracts unless changes are approved.
9. Avoid unrelated refactoring.
10. Do not create duplicate services, DAOs or models.

## 12. Working procedure

Before making code changes:

1. Inspect the relevant files.
2. Inspect related dependencies and callers.
3. Explain the issue and proposed solution.
4. Provide a short implementation plan.
5. Wait for approval before substantial changes.

After changes:

1. Explain which files changed and why.
2. Compile the project.
3. Run relevant tests.
4. Report actual test output.
5. Identify any untested behaviour or remaining concerns.

Never claim that something works without evidence.

Do not modify unrelated files merely to improve formatting.

## 13. Testing

The integration tests use `svp_test`.

The main verification command is:

`mvn clean test`

Latest recorded backend test result:

- Tests run: 32
- Failures: 0
- Errors: 0
- Skipped: 0
- Build: SUCCESS

This is a historical verified result. Run the tests again after relevant changes.

Never point integration tests at `svp`.

## 14. Git and repository rules

- Inspect `git status` before making changes.
- Never overwrite unrelated user changes.
- Never stage secrets or local configuration.
- Do not commit or push without the user's explicit approval.
- Do not delete existing project files without explaining why.
- Preserve the existing repository and branch structure.

## 15. Project documentation

Read and maintain:

- `README.md`
- `AGENTS.md`
- `docs/TASKS.md`
- `docs/CONTRACT.md`

Documentation must reflect the actual implementation.

Do not copy outdated starter-project assumptions into new documentation.

## 16. Communication

The user is a BTech CSE student and should be able to understand and explain the implementation.

Use simple explanations.

Explain important decisions, SQL operations, transactions and algorithms.

When appropriate, explain code line by line.

Do not overwhelm the user with unrelated improvements.

Work step by step and distinguish between:

- Required fixes.
- Optional improvements.
- Known limitations.
- Untested assumptions.

The objective is a correct, secure, maintainable and demonstrable college PBL project.