# LedgerCheck

Payment reconciliation with an audit trail from each finding to its original CSV record. Java 17 / Spring Boot / Maven / PostgreSQL on the backend; React / TypeScript / Vite on the frontend. All demo data is synthetic INR; money is stored and calculated as integer paise.

Personal name:

[Live read-only demo](https://ledgercheck-portfolio.opalsquid16384.chatgpt.site) · [GitHub source](https://github.com/Darshan-J-07/ledgercheck)

![Reconciliation dashboard](evidence/dashboard-before-late.png)

## Start locally

Prerequisites: JDK 17, Maven 3.9+, Node.js 22.12+ and npm. Point `JAVA_HOME` at JDK 17, with its `bin` on `PATH`. Run the following from the repository root in three terminals. Commands work in PowerShell (`npm.cmd` may be used if script execution policy blocks `npm`). The first install needs internet access.

**Terminal 1 — PostgreSQL**

```sh
cd backend/dev
npm ci
npm run db
```

This starts a real PostgreSQL 17.7 server bound to `127.0.0.1:54329`. The pinned npm wrapper supplies platform binaries without requiring a system installation or Docker. Its package version includes a beta suffix; the bundled PostgreSQL engine is 17.7. Data persists in the ignored `backend/dev/.data/` directory. Keep the terminal open; Ctrl+C stops the server. Port 54329 must be available. On Windows this path was verified directly; other supported operating systems have not been tested in this delivery.

**Terminal 2 — backend**

```sh
cd backend
mvn clean verify
java -jar target/ledgercheck-1.0.0.jar
```

Flyway creates the application tables in the `public` schema on first startup. Tests use their own `ledgercheck_test` schema and leave `public` alone. The API listens on `http://127.0.0.1:8080`.

**Terminal 3 — frontend**

```sh
cd frontend
npm ci
npm run dev
```

Open [LedgerCheck](http://127.0.0.1:5173). The Vite proxy connects `/api` to the live backend. `VITE_MOCK_API` is off by default. No automatic seeding occurs.

As an alternative database setup, `docker compose up -d --wait` at the repository root starts PostgreSQL on the same port. Use either Docker or the portable server, not both. Docker Compose was supplied but could not be executed in the verification environment because its engine was unavailable.

## Walk through the complete demo

1. Start with an empty application ledger. Click **Load sample data**, or upload `backend/fixtures/orders.csv`, `refunds.csv`, and `payouts.csv` in that order. Choose the matching record type and **2026-12-04** as the as-of date. The sample button makes these same three real API imports.
2. The dashboard shows **3 orders**, **1 matched**, **0 pending**, **2 affected**, **₹2,202.00 expected**, and **₹1,662.00 reported**. There are three findings across two orders:

   | Order | Finding | Expected | Reported | Source references |
   | --- | --- | ---: | ---: | --- |
   | ORD-002 | MISSING_PAYOUT | ₹590.00 | Not received | orders.csv, row 3; due 2026-12-04 |
   | ORD-003 | REFUND_MISMATCH | ₹150.00 | ₹100.00 | orders.csv row 4, refunds.csv row 3, payouts.csv row 3 |
   | ORD-003 | NET_MISMATCH | ₹732.00 | ₹782.00 | Same three source records |

3. Click **Inspect** on each finding. Review the amounts, explanation, source filenames, physical CSV row numbers (header is row 1), identifiers, and original fields. Close with Done or Escape. Search by order ID and filter by finding type.
4. Upload `payouts.csv` again as payouts. The receipt says **REPLAYED**, **0 inserted**, **2 skipped**, with the original import ID. Next upload `payouts-same-records.csv`, which contains the same rows in a different order and has a different digest: **IMPORTED**, **0 inserted**, **2 skipped**. Reported total stays **166200 paise**. Renaming an otherwise byte-identical file also reuses its original import ID.
5. Upload `payouts-conflict.csv`. Its first new row is valid, but row 3 changes `PAY-001`. The API rejects the entire file with a `payout_id` error on row 3. No import, ledger record, or reconciliation run is written.
6. Note the current run in the history selector. Upload `payouts-late.csv`. ORD-002's missing finding clears, **2 orders match**, **1 is affected**, and the reported total becomes **225200 paise (₹2,252.00)**. ORD-003 retains its refund and net findings.
7. Select the earlier run. Its missing finding and original totals are still present. **Return to latest** returns to the resolved current state.

Loading sample data again safely deduplicates existing records. It does not reset the ledger or remove a previously imported late payout. To revisit the pre-late state, use run history. All six downloadable fixtures are also available in **Demo guide**.

## Tests

Backend tests require the running PostgreSQL server:

```sh
cd backend
mvn test
```

The 21 tests cover physical line-number regressions for LF/CRLF/CR, atomic rejection after multiline fields, read-only write blocking, and fixture totals and source rows, identical and reordered replays, six concurrent first submissions, conflicting-ID rollback, immutable historical results, due-date boundaries, payout/refund imports before orders, multiple payouts, duplicate IDs within a file, malformed input, dates, amounts, headers and UTF-8.

For the browser acceptance test, first run a **separate backend** in another terminal from `backend/`:

```sh
java -jar target/ledgercheck-1.0.0.jar --server.port=8081 "--spring.datasource.url=jdbc:postgresql://127.0.0.1:54329/ledgercheck?currentSchema=ledgercheck_browser" --spring.flyway.schemas=ledgercheck_browser --spring.flyway.default-schema=ledgercheck_browser
```

Then run:

```sh
cd frontend
npx playwright install chromium
npm run test:e2e
```

The two browser scenarios include the full reconciliation flow plus unmatched refund/payout labels and neutral expected placeholders. The test starts Vite on port 5174, points it at backend port 8081, and clears **only the dedicated `ledgercheck_browser` schema** before running. Keep that schema exclusive to disposable tests. It exercises the entire browser upload/review/replay/conflict/late-payout/history flow, mobile width, search, filters, Escape, focus restoration, and checks for uncaught browser errors. Screenshots go to `evidence/`; Playwright's HTML report goes to `frontend/playwright-report/`. To use an existing Chromium binary instead of downloading one, set `CHROMIUM_PATH` to its absolute executable path.

Production frontend check:

```sh
cd frontend
npm run build
```

See [VERIFICATION.md](VERIFICATION.md) for commands actually executed and observed results.

## API contract

`POST /api/v1/imports/{orders|refunds|payouts}` accepts multipart `file` and optional ISO `asOf`. If omitted, `asOf` is the current UTC date. Returns:

```json
{"importId":"uuid","status":"IMPORTED","insertedRows":2,"skippedRows":0,"runId":"uuid"}
```

Status is `IMPORTED` for a new digest, including a file whose rows all already exist; `REPLAYED` means the exact type/digest was imported previously. Each successful request, including a replay, records a new reconciliation snapshot at the requested as-of date. Exact replays keep the existing import ID.

Invalid input returns HTTP 400, with no ledger changes:

```json
{"message":"File rejected atomically. No ledger records changed.","rowErrors":[{"row":3,"field":"payout_id","reason":"ID PAY-001 already has different values. Use the original row or a new ID."}]}
```

Row 1 identifies header errors; row 0 identifies request-level date errors. Oversized files return HTTP 413. Unsupported types, invalid UTF-8, malformed CSV and empty files are rejected. Headers must match the documented order exactly. IDs permit 1–100 letters, digits, dots, colons, underscores or hyphens. Amounts must be canonical non-negative integers of at most 10,000,000,000 paise per field. Dates must be real `YYYY-MM-DD` dates. Maximum 5 MB and 10,000 data rows per import; multiline fields are not valid source values.

`GET /api/v1/reconciliations/latest` and `GET /api/v1/reconciliations/{runId}` return the shared result contract (`runId`, `asOf`, `currency`, `summary`, `findings`). No run returns structured HTTP 404. Each finding has `id`, `type`, `orderId`, nullable `expectedMinor` and `reportedMinor`, `message`, and `sources`. Sources contain `kind`, `recordId`, `fileName`, `row`, plus additive `values` with the original CSV fields. `GET /api/v1/reconciliations` lists the 100 most recent runs for the UI; older runs remain addressable by ID. `GET /api/v1/health` is a simple application liveness endpoint. `GET /api/v1/config` reports `readOnly`, which controls the UI. Server enforcement remains authoritative.

## Reconciliation and integrity

- Expected net = gross − sum of recorded refunds − expected fee. Refund mismatch is evaluated separately from net mismatch. Pending applies strictly before the due date; missing applies on and after it, using the run's as-of date.
- `UNKNOWN_ORDER` flags either payout or refund records without a source order. Imports always reconcile the whole current ledger, so a later order resolves these findings. The as-of date determines overdue status, not which imported source rows are included.
- Two distinct payout IDs for one order produce `MULTIPLE_PAYOUTS` with both records. No matching decision is made for that order. The reported total includes all unique received payouts, including unmatched and conflicting payouts, so it reflects actual imported money.
- Affected order count counts distinct **known** orders with findings. Unknown source records appear as findings without increasing the known-order count. A known order is exactly one of matched, pending, or affected.
- The `(kind, record_id)` primary key enforces source identity. SHA-256 and `UNIQUE(kind,digest)` enforce file identity. A transaction-scoped PostgreSQL advisory lock serializes ledger writers across application instances, then validation and insertion occur in a single transaction. This prioritizes clarity and correctness for the local demo over high write throughput.
- Source values are immutable. Financial values are stored in generated PostgreSQL `BIGINT` paise columns, with range and required-value constraints; the exact original CSV fields are retained in JSONB for tracing. Generated values cannot drift from their source. Original provenance is on `source_records`; `import_rows` also retains each successful file/row association, including deduplicated rows. Findings display the first-ingested source location. Reconciliation results embed a copy of their supporting source values and are protected by database triggers against update/delete. Administrative schema/table truncation is intentionally used only by the test harness.

## Configuration and layout

| Setting | Default |
| --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://localhost:54329/ledgercheck` |
| `DATABASE_USER` | `ledgercheck` |
| `DATABASE_PASSWORD` | `ledgercheck_local` |
| `PORT` | `8080` |
| `BIND_ADDRESS` | `127.0.0.1` (set `0.0.0.0` for hosting) |
| `READ_ONLY` | `false` (set `true` to reject API writes before multipart parsing) |
| `FRONTEND_ORIGIN` | `http://localhost:5173` |
| `BACKEND_URL` (Vite proxy target) | `http://127.0.0.1:8080` |
| `VITE_API_BASE_URL` | Empty: same-origin proxy |
| `VITE_MOCK_API` | `false` |
| `TEST_DATABASE_URL` | JDBC URL with `currentSchema=ledgercheck_test` |
| `E2E_DATABASE_URL` | PostgreSQL connection URL for the browser-test database |

For a direct cross-origin frontend connection, copy `frontend/.env.example` to `.env.local`, set `VITE_API_BASE_URL`, and set the backend's `FRONTEND_ORIGIN` to the exact frontend origin. Restart the affected processes after changing configuration. Mock mode uses `frontend/src/sampleResponse.ts` and disables imports; all reported live verification used mock mode off.

```text
backend/       Java application, Flyway migrations, tests, fixtures, dev database launcher
frontend/      React dashboard, shared API types, development mock, browser test
evidence/      Screenshots captured from the working application
compose.yaml   Alternative PostgreSQL setup
```

The complete Java/PostgreSQL application is a local, single-workspace demo with synthetic records and development credentials. It has no authentication, payment-provider connection, tenancy, or corrections/versioning workflow. The public deployment is a separate read-only snapshot server as described below. The default API and database bind to loopback. Dependency downloads and optional Google Fonts need internet; the interface falls back to local sans-serif fonts offline.

## Read-only public deployment

The [public demo](https://ledgercheck-portfolio.opalsquid16384.chatgpt.site) serves the **Baseline** and **Late payout** results exported from a verified Java/Spring Boot + PostgreSQL Chromium run. Its small server runs on Sites/Cloudflare Workers, serves the same React production build, and rejects every non-read request with HTTP 403. It has no writable database or visitor uploads. This deployment does **not** host the Java process or PostgreSQL; use the local startup path for the complete import pipeline. No paid database or hosting service was provisioned.

Visitors can inspect source values and choose snapshots with the two buttons or run-history selector. The UI obtains its mode from the server, hides import controls and identifies the read-only mode. Snapshot history timestamps identify the seed export, not the original database run creation times. The snapshot run IDs and source records are preserved from the real engine responses.

To regenerate the hosted artifact after the full backend/browser tests pass:

```sh
node backend/hosting/seed-demo.mjs
node --test backend/hosting/worker.test.mjs
node backend/hosting/build.mjs
node backend/hosting/preview.mjs
```

The preview is at http://127.0.0.1:4173. From frontend/, run `npx playwright test -c playwright.hosted.config.ts`. Set `DEMO_URL` to the published origin to run the same dashboard/history/source/403 check against production. The generated Worker is `dist/server/index.js`. The tracked source is in `backend/hosting/`; the generated bundle is ignored.

Java deployments can independently enforce read-only mode with `READ_ONLY=true`. API writes are rejected before file parsing. `BIND_ADDRESS` remains loopback by default and can be set to `0.0.0.0` for a hosting platform. The full upload workflow stays enabled locally with `READ_ONLY=false`.

GitHub Actions is defined in `.github/workflows/verify.yml`: real PostgreSQL backend tests, production frontend build, both local Chromium scenarios, snapshot export, Worker checks, and the read-only Chromium scenario. See VERIFICATION.md for actual run status rather than assuming the workflow has passed remotely.

## Portfolio copy

Personal name:

**Resume bullet:** Built a Java/Spring Boot, PostgreSQL and React payment reconciliation app with atomic CSV imports, concurrent duplicate protection, source-row tracing and immutable run history; verified missing payouts, refund/net discrepancies and late-payout resolution end to end.

**Portfolio description:** LedgerCheck reconciles synthetic INR orders, refunds and payouts, then connects each discrepancy to its source file and row. Its verified demo shows a correct payment, a missing payment, an incorrect refund, safe repeat imports and a late settlement while preserving earlier audit results.
