# svp-core : P1 starter (database + allocation logic)

This is the P1 part of the Street Vendor Spot Permit project. It runs from the terminal - no web server needed yet.

## What is already done (verified)
- `sql/schema.sql` and `sql/seed.sql` - all tables, the one-holder-per-slot rule, sample data (tested on MySQL 8)
- `model/`, `util/Db.java`, most DAO classes, the two test programs `ConcurrencyDemo` and `DrawDemo`
- `AGENTS.md` - standing instructions for Antigravity
- `docs/TASKS.md` - today's tasks with copy-paste prompts
- `docs/CONTRACT.md` - the methods your teammates will call

## What YOU (with the AI agent) build today - four methods
| Task | File | Method |
|---|---|---|
| 2 | `dao/SlotDao.java` | `listSlots` |
| 3 | `dao/PermitDao.java` | `holdSlot`  (the heart of the project) |
| 4 | `service/DrawService.java` | `runDraw` |
| 5 | `service/WaitlistService.java` | `promoteForSlot` |

They currently throw `UnsupportedOperationException("TODO ...")`. Each has a detailed spec in its comment.
The folder `reference/` holds a tested answer key (as `.txt` files). Do not open it unless you are stuck for over an hour.

## Setup (about 1 hour)
1. Install **JDK 17** (or newer), **Maven**, **MySQL 8** (with MySQL Workbench) and **Antigravity**.
2. Create the database: open `sql/schema.sql` in MySQL Workbench and run it, then run `sql/seed.sql`.
   (Or in a terminal: `mysql -u root -p < sql/schema.sql` then `mysql -u root -p < sql/seed.sql`.)
3. Copy `src/main/resources/db.properties.example` to `src/main/resources/db.properties` and put your MySQL password in it.
4. Open the `svp-core` folder in Antigravity (File > Open Folder). Set the review policy to "Request Review" while learning,
   and use Planning mode for each task. `AGENTS.md` at the project root is read by the agent; if your Antigravity version
   also has a Rules panel, you can paste the "Hard rules" section there too.
5. Check it compiles:  `mvn -q compile`
6. Open `docs/TASKS.md` and start with Task 1.

## Expected results when everything works
```
=== T1: 50 vendors, same slot, same moment, 20 rounds ===
NAIVE (check, then insert): rounds with duplicate holders = 20 / 20   (worst round had ~50 holders for ONE slot)
SAFE  (database rule)     : rounds with a problem        = 0 / 20
RESULT: PASS
```
and `DrawDemo` ends with `RESULT: PASS` (all checks PASS).

## Troubleshooting
- **"Public Key Retrieval is not allowed"**: keep `allowPublicKeyRetrieval=true&useSSL=false` in the URL in `db.properties`.
- **"Access denied"**: wrong password in `db.properties`, or use the same user you use in Workbench.
- **"db.properties not found"**: you only have `db.properties.example`; copy it to `db.properties`.
- **"Unknown database 'svp'"**: run `sql/schema.sql` first.
- **Maven cannot find a library version**: ask the agent to choose the nearest available version of that library in pom.xml.
- **ConcurrencyDemo says "Too many connections"**: MySQL allows 151 connections by default; the demo uses 50. Close other tools using the database.
- **Tests behave oddly after a crash**: reset the database (re-run schema.sql then seed.sql).

Note: the Java code was compiled and both demos were run against MySQL 8.0 with a different JDBC driver than the one in pom.xml.
The pom.xml itself was not run through Maven in my environment, so version problems are possible - see above.
