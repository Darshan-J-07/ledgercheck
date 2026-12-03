# LedgerCheck release verification

Verified **4 December 2026**, Windows, JDK 17.0.12, Maven 3.9.12, Node.js 25.8.0, PostgreSQL 17.7 and installed Chromium `chromium-1255`. Mock mode was off throughout release checks.

Personal name:

Live demo: https://ledgercheck-portfolio.opalsquid16384.chatgpt.site

Repository: https://github.com/Darshan-J-07/ledgercheck

## Bug reproduction and backend check

`mvn -q -Dtest=CsvPhysicalLineTest test` reproduced three failures before the fix: the invalid amount on physical line 4 was reported as row 3 for LF, CRLF and CR. The parser now resolves CSV record character offsets against physical line starts. Record limits still count records. Existing BOM, quoted-field and CRLF support remains covered.

The UI used payout labels for every UNKNOWN_ORDER. Shared amount-label logic now distinguishes unmatched refund and payout source kinds in both table and dialog, with an em dash for unavailable expected amounts. Existing missing-payout and refund-mismatch labels remain intact.

Commands actually run:

```powershell
# backend/dev
npm.cmd run db
# backend, JAVA_HOME pointing to JDK 17
mvn -q -Dtest=CsvPhysicalLineTest test # initial failing reproduction
mvn -q clean verify
```

Final full suite: **21 passed, 0 failures, 0 errors, 0 skipped**. This comprises 5 CsvInput tests, 3 physical-line cases, 11 PostgreSQL integration tests and 2 read-only filter tests. [Surefire summaries](evidence/backend-test-results.txt).

The multiline integration case contains an invalid quoted ID starting on line 2, an invalid amount on line 4 and a valid trailing refund. Rejection leaves zero source records, imports and runs. Six concurrent first imports using two different digests insert exactly two payouts and retain 166200 reported paise. Exact/reordered replays, conflict rollback, original source rows, pending/missing boundary, unknown-order resolution, multiple payouts and immutable earlier snapshots all pass.

An initial clean attempt hit Windows' running-JAR lock; the owned server was stopped and the clean suite rerun. Restricted-process attempts were superseded by the final passing suite.

## Frontend production build check

From frontend/: `npm.cmd run build` passed TypeScript and Vite production bundling (1583 modules; approximately 222 KB JavaScript before gzip). The exact production assets are embedded in the hosted build.

## Full local Chromium check

The release JAR ran on port 8081 against PostgreSQL schema `ledgercheck_browser`:

```powershell
java -jar target/ledgercheck-1.0.0.jar --server.port=8081 "--spring.datasource.url=jdbc:postgresql://127.0.0.1:54329/ledgercheck?currentSchema=ledgercheck_browser" --spring.flyway.schemas=ledgercheck_browser --spring.flyway.default-schema=ledgercheck_browser
# frontend; CHROMIUM_PATH pointed to the installed Chromium executable
npm.cmd run test:e2e -- --reporter=line
```

**2 scenarios passed in 13.6 seconds**, with real multipart uploads and no mocked API responses:

- Empty ledger to three fixture imports: 1 matched, 0 pending, 2 affected; expected 220200 and reported 166200 paise.
- ORD-002: 59000 expected, missing payout, orders.csv row 3 and due date. ORD-003: refund 15000 versus 10000 and net 73200 versus 78200; order row 4, refund row 3, payout row 3.
- Exact/reordered repeat imports and four simultaneous HTTP replay submissions insert zero rows; reported total remains unchanged.
- Conflict upload returns HTTP 400 and visible row 3 / payout_id error, with no valid-leading-row insertion.
- Late payout clears ORD-002, yields 2 matched / 1 affected and 225200 reported; ORD-003 remains flagged. Earlier run JSON stays exactly equal and is inspectable in history.
- Search/filter/empty states, Escape/focus restoration, 390px mobile width and no uncaught errors in the main flow.
- Unmatched refund/payout imports verify Refund amount versus Net payout/Reported net and neutral expected placeholders in table and detail views.

## Read-only server and artifact check

```powershell
node backend/hosting/seed-demo.mjs
node --test backend/hosting/worker.test.mjs
node backend/hosting/build.mjs
node backend/hosting/preview.mjs
# frontend
npx.cmd playwright test -c playwright.hosted.config.ts
```

Two Worker tests passed, covering POST/PUT/PATCH/DELETE rejection across JSON/text/multipart bodies, unchanged snapshots, both results/history APIs, source rows and unknown-run 404 responses. The local read-only production artifact passed its Chromium scenario in **4.4 seconds**: both snapshots and dialogs work; upload controls are absent; a real multipart POST returns 403 without changing results.

The Java API was separately started on 8083 with `--app.read-only=true`. A plain-text POST to `/api/v1/imports/refunds` returned structured 403 before multipart parsing; `/api/v1/config` returned `readOnly=true`. `BIND_ADDRESS` is configurable with loopback as its default.

## Public deployment and live check

Sites source commit `cb74a6cf9a3dd520e4c9d95ba9740157cc36f6ce` was pushed through the source helper and packaged. Version 1 deployed successfully with the explicitly requested public access. No paid hosting or database was provisioned. Deployment identifiers are retained in backend/hosting/deployment.json.

With `DEMO_URL=https://ledgercheck-portfolio.opalsquid16384.chatgpt.site`, the hosted Chromium scenario passed in **6.7 seconds**. It checked dashboard totals, dialogs, baseline/late run history, mobile width and a real multipart upload rejection. An independent unauthenticated HTTP POST returned structured **403**. Config returned `readOnly=true`, `mode=immutable-snapshots`.

The published app was opened in the in-app browser. Switching Late payout to Baseline displayed 1 matched / 2 affected, ₹1,662 reported; ORD-002 inspection showed ₹590, its due date and orders.csv row 3. The live tab was left open.

## Privacy, GitHub and CI check

The supplied folder had no Git repository or remote, so no earlier local Git history existed. Existing source/fixtures were retained. The public repository Darshan-J-07/ledgercheck was created under the browser's authenticated GitHub account.

Publication files were checked for private keys, credential prefixes, API-key assignments, absolute user paths and personal contact data. Matches were the deliberately synthetic `ledgercheck_local` development password and CSS text, not live credentials. Database data, dependencies, generated bundles, logs, environment files and traces are excluded. Personal name fields remain blank. Sites credentials passed only through hidden stdin and were not saved in project files.

The GitHub integration's create-file operation returned **403 Resource not accessible by integration**, and direct credential-manager/SSH probes were unavailable. The authorized ordinary `git push -u origin main` nevertheless succeeded through the environment's Git authentication. The verified application source was published at commit `6f48ea9b63ef1f6577a175aa568429869f17dc58`; `origin/main` tracks the public repository. No token was requested from the user or saved in project files. The earlier connector error did not block publication.

The GitHub Actions workflow runs PostgreSQL backend tests, frontend build, both Chromium scenarios, Worker checks and read-only browser verification. Remote CI status is checked after the final documentation push; see the release handoff for the exact final commit and run URL.

The first GitHub Actions run passed backend tests and the frontend build but failed browser installation because `ubuntu-latest` selected Ubuntu 26.04, which the pinned Playwright 1.56.1 does not support. The workflow now explicitly selects Ubuntu 24.04; application test coverage is unchanged.

CI's npm install also surfaced Vite development-server advisories. The npm audit report identified Vite 7.3.8 as the non-major fix; it was pinned in the release and the frontend rebuilt. The follow-up frontend npm audit reported **0 vulnerabilities**. Both PostgreSQL-backed Chromium scenarios passed again in **28.3 seconds**, and both Worker tests passed after the update. No Vite development server is exposed by the public Worker. This npm audit does not cover Maven dependencies.

The supported-runner workflow passed remotely on Linux: [run 47187368326](https://github.com/Darshan-J-07/ledgercheck/actions/runs/47187368326), commit `a070746eb47de3c701f5341ea62017c84b35def3`. It verified all 21 PostgreSQL backend tests, frontend production build, both local Chromium scenarios, Worker tests and the read-only Chromium workflow. The subsequent Vite update is checked by its own final CI run, linked in the release handoff.

The patched production bundle was also pushed to Sites source commit `1df8e91f5c8127d60f4f595d312f1e9dd9a78bd9` and successfully published as version 2 at the same public URL. The current deployment identifiers are in backend/hosting/deployment.json; version 1 above records the initial live verification.

## Limits

The public demo serves immutable snapshots exported by Java/PostgreSQL; Java/PostgreSQL itself is not hosted. Run locally for full imports. Comprehensive accessibility, dependency vulnerability scanning and load testing are unverified. [Initial delivery verification](backend/docs/VERIFICATION_2026-12-03.md) is retained as historical evidence; Linux CI, when successful, supersedes its Windows-only limitation for the exercised workflow.
