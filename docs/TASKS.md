# Today's tasks (P1 capability check)

Goal for today: make `ConcurrencyDemo` and `DrawDemo` print **RESULT: PASS**, and be able to explain why.
Rough time with an AI agent: setup 1-2 h, Tasks 2-5 about 4-6 h in total. If Task 3 passes by midday, you can do P1.

## How to use Antigravity for each task
1. Open `AGENTS.md` once so the agent has its rules. Start a NEW agent conversation for each task.
2. Choose **Planning** mode. Paste the task prompt below. Read the plan it writes. Fix anything wrong, then approve.
3. Let it write the code, then make it run the check command and show the real output.
4. Ask: "Explain the code you wrote line by line in simple words." Write 3 lines in your own notes.
5. Commit to Git (message = task name).

If the agent gets stuck three times in a row, stop and read the matching comment block in the stub file again; the spec is there.

---
## Task 0 - Setup  (see README.md)
Done when: `mysql` shows the tables, `src/main/resources/db.properties` exists, and `mvn -q compile` succeeds.

## Task 1 - Understand the database (do NOT skip, 20 minutes, no coding)
Read `sql/schema.sql`, especially the `permit` table. Then answer in your own words (write 2 lines each):
1. What does `holds_slot` equal when a permit is CANCELLED? When it is ACTIVE?
2. Why can the table have many CANCELLED rows for one slot but only one RESERVED/ACTIVE row?
3. Why is this safer than checking "is the slot free?" in Java first?
4. What does `uq_vendor_once` prevent?
Prompt to learn it: *"Explain the permit table in sql/schema.sql to a beginner. Use a small example with 3 vendors and one slot. Do not change any file."*

## Task 2 - listSlots  (`dao/SlotDao.java`)
Prompt: *"Plan, then implement only SlotDao.listSlots exactly as described in its comment. Then create a tiny
com.svp.demo.SlotListDemo with a main method that prints the Market Road (zone 1) MORNING slots as a table
(slot, FREE/TAKEN, demand) and run it with mvn exec:java. Do not touch other files."*
Done when: SlotListDemo prints 10 rows (M-01 to M-10), all FREE, demand HIGH.

## Task 3 - holdSlot  (`dao/PermitDao.java`)  <- the heart of the project
Prompt: *"Plan, then implement only PermitDao.holdSlot exactly as described in its comment. Do not add any
'check if free' query. Then run ConcurrencyDemo and show me the full output."*
Done when: ConcurrencyDemo prints `RESULT: PASS` (NAIVE shows many duplicates, SAFE shows 0 problems).
Self-check: can you explain why NAIVE fails and SAFE does not?

## Task 4 - runDraw  (`service/DrawService.java`)
Prompt: *"Plan, then implement only DrawService.runDraw exactly as described in its comment. Run DrawDemo and show me
the full output. Tell me which checks pass and which fail."*
Done when: the draw checks PASS (every application decided, no slot with two holders, existing vendors first,
same seed gives same result). The promotion checks may still FAIL - that is Task 5.

## Task 5 - promoteForSlot  (`service/WaitlistService.java`)
Prompt: *"Plan, then implement only WaitlistService.promoteForSlot exactly as described in its comment. Run DrawDemo."*
Done when: DrawDemo prints `RESULT: PASS`.

## Task 6 - Wrap up (30 minutes)
- Run both demos once more from a freshly reset database. Save the output text in docs/results.txt (this goes in the paper).
- Push to GitHub. Send teammates `docs/CONTRACT.md`.
- Write 5 lines in docs/NOTES.md: what each of the 4 methods does, in your own words.
- Viva practice - answer without looking: (1) why a database rule instead of Java checks, (2) what a transaction is and why
  the draw uses one, (3) why a seed is saved, (4) why existing vendors go first (the Street Vendors Act), (5) what happens when a permit is cancelled.

## How to judge yourself at the end of the day
- Tasks 2-5 pass AND you can answer the 5 viva questions: you can do P1 - continue with Day 2.
- Tests pass but you cannot explain them: spend tomorrow morning on explanations before adding features.
- Stuck on Task 3 or 4 for more than 2 hours: compare with `reference/`, then re-implement it yourself, or swap with a teammate
  (P3 is the lower-risk role).

## Day 2 and after (only if you continue as P1)
1. `ApplicationService.submit` with eligibility checks and reason codes (see CONTRACT.md).
2. Convert the two demos into JUnit tests (`src/test/java`) and run `mvn test`.
3. Permit status changes (ACTIVE, EXPIRED, REVOKED) with audit rows, and a daily expiry job that calls `promoteForSlot`.
4. Help P3 and P2 connect their pages to your methods.
