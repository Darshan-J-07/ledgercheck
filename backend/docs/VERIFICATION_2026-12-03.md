# LedgerCheck verification

Verified on **3 December 2026**, Windows, using JDK 17.0.12, Maven 3.9.12, Node.js 25.8.0, Spring Boot 3.5.16 and real PostgreSQL 17.7. Browser testing used Chromium (the installed Playwright `chromium-1255` binary). All live checks used the real API with mock mode disabled.

Personal name:

## Local startup check

Commands executed from the corresponding directories:

```powershell
# backend/dev
npm.cmd install --no-audit --no-fund
npm.cmd run db

# backend, with JAVA_HOME set to the installed JDK 17
mvn -q clean verify
mvn -q verify
java -jar target/ledgercheck-1.0.0.jar

# frontend
npm.cmd install --no-audit --no-fund
npm.cmd run build
npm.cmd run dev
```

The delivered `backend/dev/db.mjs` initialized a fresh cluster and printed PostgreSQL 17.7 ready on `127.0.0.1:54329`. The backend applied migrations V1 and V2 to a fresh `public` schema and started on port 8080. Maven's final verification applied V2 to the isolated test schema and passed. The frontend's production build passed TypeScript compilation and Vite bundling. HTTP checks returned frontend **200** and API `{"status":"UP"}`.

Initial attempts encountered a stopped Docker engine and sandbox restrictions on network connections. Verification proceeded using the workspace-local PostgreSQL launcher and permitted local server execution. No Docker verification is claimed.

## Backend test check

`mvn -q test`, `mvn -q clean verify`, and the final `mvn -q verify` were executed against PostgreSQL. The final suite passed **15 tests: 0 failures, 0 errors, 0 skipped** (5 parser tests and 10 database integration tests).

The integration tests verified the baseline fixture totals, original source filenames/rows, stable import IDs on exact replays, zero inserts from reordered duplicate files, atomic rollback, historical immutability, pending versus missing on the due-date boundary, unmatched payouts/refunds being resolved by later orders, multiple distinct payouts for one order, and duplicates/conflicts within one file. The concurrency test released **six first-import requests** together across threads, using two different file digests with the same payout IDs. The aggregate insert count was **2**, the payout record count was **2**, and the reported total was **166200 paise**.

Surefire's machine-generated summaries were copied to [evidence/backend-test-results.txt](evidence/backend-test-results.txt).

## Browser acceptance check

The isolated backend was started with the actual command below from `backend/`:

```powershell
java -jar target/ledgercheck-1.0.0.jar --server.port=8081 "--spring.datasource.url=jdbc:postgresql://127.0.0.1:54329/ledgercheck?currentSchema=ledgercheck_browser" --spring.flyway.schemas=ledgercheck_browser --spring.flyway.default-schema=ledgercheck_browser
```

From `frontend/`, `CHROMIUM_PATH` was set to the installed Chromium executable, then:

```powershell
npm.cmd run test:e2e
```

Playwright started Vite at port 5174, targeting the live API at 8081. The final run passed **1 complete end-to-end scenario** in **11.8 seconds** (the scenario itself took 5.8 seconds). It reset only the disposable browser-test schema. No API responses were mocked.

| Acceptance case | Observed result |
| --- | --- |
| Empty database, upload three fixtures | Browser showed 1 matched, 0 pending, 2 affected, expected 220200 and reported 166200 paise; 3 findings |
| Inspect ORD-002 | ₹590.00 expected, no reported payout, orders.csv row 3, due 2026-12-04 |
| Inspect ORD-003 | Refund ₹150.00 versus ₹100.00; net ₹732.00 versus ₹782.00; order row 4, refund row 3, payout row 3 |
| Same payout file again | REPLAYED, 0 inserted, 2 skipped |
| Different file, same payout records | IMPORTED, 0 inserted, 2 skipped; reported total remained 166200 |
| Four simultaneous HTTP replay submissions | All succeeded with 0 inserted; unique payouts stayed counted once |
| Valid new row plus conflicting PAY-001 | HTTP 400; visible row 3 / payout_id error; new PAY-NEW absent and ledger unchanged |
| Late ORD-002 payout | Missing finding cleared; 2 matched, 1 affected; reported total 225200; ORD-003 still had two findings |
| Earlier run | GET returned the exact earlier JSON snapshot; selecting it in the UI restored its missing finding and original totals |
| Search/filter/empty result | Order search and type filter narrowed findings; no-match state and Clear filters worked |
| Keyboard | Escape closed inspection; focus returned to the originating Inspect button |
| Mobile | 390 × 844 viewport; no document overflow; findings became readable cards; inspection still worked |
| Browser errors | No uncaught page errors |

The first browser passes exposed a Strict Mode dialog lifecycle bug, missing focus restoration, and mobile header overflow. These were corrected and the complete scenario was rerun successfully. A test locator was also made specific to the import receipt to avoid confusing it with the progress status.

## Preview check

The user-facing preview at [http://127.0.0.1:5173](http://127.0.0.1:5173) connects to backend 8080 and the separate application ledger in `public`. The in-app browser was opened, **Load sample data** was clicked, and the visible result showed **1 matched**, **0 pending**, **2 affected**, **₹2,202.00 expected**, **₹1,662.00 reported**. Inspecting ORD-003 showed the original order/refund/payout fields with the expected file and row references. Closing the dialog returned focus to its Inspect button.

The preview is intentionally left at the initial discrepancy state so a reviewer can perform the late-payout step. The full late-payout flow was already verified in the isolated browser schema.

## Saved evidence

- [Baseline dashboard](evidence/dashboard-before-late.png)
- [Missing payout source](evidence/missing-payout-source.png)
- [Refund source trace](evidence/refund-source-trace.png)
- [Atomic conflict error](evidence/atomic-conflict-error.png)
- [Dashboard after late payout](evidence/dashboard-after-late.png)
- [Mobile layout](evidence/mobile.png)
- [Baseline API response](evidence/baseline-result.json)
- [API response after late payout](evidence/after-late-result.json)
- [Database counts, stored money types and migration audit](evidence/database-audit.json)

The database audit is read-only. It checks both application and browser-test schemas, confirms PAY-NEW is absent, and records PostgreSQL's generated `BIGINT` money columns and applied migration versions. Screenshots and JSON are captured from actual runs; the UUIDs are specific to those runs.

## Unverified scope

Docker Compose startup, operating systems other than Windows, other browser engines, screen-reader behavior, production deployment, authentication, multi-tenancy, payment-provider connections, large-volume throughput, dependency vulnerability scanning and a comprehensive accessibility audit were not verified. This delivery is a local synthetic-data demo. No production or external payment activity was performed.
