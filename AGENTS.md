# AGENTS.md - standing instructions for the AI agent (read this before every task)

## Who I am
I am a beginner student (3rd semester BTech CSE). Explain things in simple words. I must be able to explain
every line you write in a viva, so keep the code short, readable and commented.

## The project
Street Vendor Spot Permit & Micro-Zone Allocation System (college PBL, course "Java and J2EE").
Vendors rank up to 3 slot+shift choices. An admin runs a recorded random draw (existing vendors first).
Losers go on a waiting list and are promoted automatically when a slot frees up. Every decision is saved
with a reason in an audit log. An AI model (made by a teammate) later supplies "demand" levels per slot.

I am "P1": I own the database, the DAO classes and the allocation logic (draw, waiting list, audit).
Teammates P2 (vendor pages), P3 (admin pages, login) and P4 (AI, tests) call my methods - see docs/CONTRACT.md.

## Tech stack (do NOT change)
- Java 17, Maven, plain JDBC (no Spring, no Hibernate, no Lombok), MySQL 8
- Packages: com.svp.model, com.svp.dao, com.svp.service, com.svp.util, com.svp.demo
- Later (not today): Servlets + JSP on Tomcat 10.1 (jakarta.servlet), written by teammates

## Hard rules
1. The "one holder per slot + shift" rule lives in the DATABASE (UNIQUE keys on the `permit` table). Never replace it
   with "check first, then insert" code and never remove or weaken those keys.
2. Do NOT change sql/schema.sql unless I explicitly ask. If you think it needs a change, STOP and tell me why.
3. Use PreparedStatement for every SQL statement. Never build SQL with string concatenation of user values.
4. Draws and promotions run inside ONE transaction (setAutoCommit(false), commit, rollback on error).
5. Audit rows are append-only: only INSERT into audit_log.
6. Give each status change a short plain-English reason.
7. Never print or commit passwords. Real settings live in src/main/resources/db.properties (git-ignored).

## How to work with me
- Work on ONE task at a time from docs/TASKS.md. Before coding, write a short plan (3-6 bullet points) and wait for me.
- After coding, run the check command from the task and show me the real output. Do not say "done" without running it.
- Keep every method small. Add a comment above each block saying what it does and why.
- If a command fails, show me the full error and explain it in simple words before fixing it.
- When finished, tell me in 5 lines what each new/changed file does (I use this for my notes).

## Commands
- Compile:           mvn -q compile
- Concurrency test:  mvn -q compile exec:java -Dexec.mainClass=com.svp.demo.ConcurrencyDemo
- Draw/waitlist test: mvn -q compile exec:java -Dexec.mainClass=com.svp.demo.DrawDemo
- Reset database:    mysql -u root -p < sql/schema.sql   then   mysql -u root -p < sql/seed.sql

## Definition of done (today)
ConcurrencyDemo prints RESULT: PASS and DrawDemo prints RESULT: PASS.
