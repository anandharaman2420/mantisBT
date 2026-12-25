# Testing & Verification Evidence

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [STATUS.md](STATUS.md) · [FEATURES.md](FEATURES.md) · [API.md](API.md) · [FRONTEND.md](FRONTEND.md) · [PRODUCTION_RUNBOOK.md](../PRODUCTION_RUNBOOK.md)

**Evidence snapshot:** 2026-12-25, Phase 13 Step 5 implementation in the uncommitted worktree on branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a115ec34c170e4e7f63d8b65b0b8ee4ec7d`. Focused organization management tests passed 4/4; clean full H2 verification passed 184/184 across 27 classes. PostgreSQL/frontend/browser checks have not been run for Step 5.
**Rule:** only checks actually executed are reported as passed. Unverified/blocked items are listed explicitly in §6.

## 1. Environment Observed

| Tool / resource | Observed during Phase 12 verification |
|---|---|
| Java runtime | 21.0.11 (project compiles with target Java 17; CI sets up JDK 17, which was **not** executed locally) |
| Maven / Spring Boot | Maven 3.9.x; Spring Boot 3.3.5; backend `pom.xml` |
| Node / npm | Node v22.12.0, npm 10.9.0 (CI uses Node 20; Angular 18 / Playwright ^1.66.0) |
| PostgreSQL | Local installed **PostgreSQL 18.4** at `C:\Program Files\PostgreSQL\18\bin`; compose/CI target is `postgres:16` (not run locally) |
| Playwright browsers | Cached Chromium/Firefox/WebKit available; final authoritative Phase 12 run used Chromium |
| Docker | Docker CLI/Compose/engine **not installed** locally; Dockerfiles/compose/CI written but not built/run locally |
| Python | Python 3.12.11; `pgserver`, `psycopg2`, `pymysql` and `PyYAML` not installed locally |

## 2. Backend Tests

### 2.1 H2 / unit + Spring-context suite — PASSED (Phase 13 Step 3 baseline)

Command executed for Step 2 (from repo root; exit 0):

```powershell
mvn -B -ntp -f backend/pom.xml test
```

Result (executed 2026-12-25): **26 test classes, 179 tests, 0 failures, 0 errors, 0 skipped** on H2 in-memory PostgreSQL mode (`application-test.yml`; Flyway disabled, `ddl-auto=create-drop`). The suite includes the 11-test tenant authentication/security integration class. Tenant fixtures explicitly create active organization memberships; no production authorization fallback was added for test-only users.

Step 5 focused command (executed 2026-12-25): `mvn -B -ntp -f backend/pom.xml -Dtest=OrganizationManagementIntegrationTest test` — **4 tests, 0 failures, 0 errors, 0 skipped**. Coverage includes organization creation/update and cross-org denial, membership role hierarchy and last-owner safeguards, platform metadata separation/API-token rejection, SOAP explicit multi-org selection, malformed-header rejection, safe single-membership fallback, and foreign project/issue rejection.

Step 5 clean full regression command (executed 2026-12-25): `mvn -B -ntp -f backend/pom.xml clean test` — **27 test classes, 184 tests, 0 failures, 0 errors, 0 skipped**. These are H2 results; PostgreSQL, frontend and browser verification were not run for Step 5.

| Test class | Tests |
|---|---:|
| `com.mantis.api.ApiCompatibilityIntegrationTest` | 23 |
| `com.mantis.api.ApiDisabledIntegrationTest` | 3 |
| `com.mantis.api.ApiRateLimitIntegrationTest` | 1 |
| `com.mantis.config.CorrelationIdFilterTest` | 2 |
| `com.mantis.config.StartupSecurityValidatorTest` | 4 |
| `com.mantis.security.LoginThrottleTest` | 16 |
| `com.mantis.security.OrganizationAuthenticationIntegrationTest` (new Step 3) | 11 |
| `com.mantis.service.EntitlementServiceTest` | 5 |
| `com.mantis.service.OrganizationDomainIntegrationTest` (new Step 2) | 3 |
| `com.mantis.service.ReleaseNotesTest` | 8 |
| `com.mantis.service.StatusCategoryServiceTest` | 3 |
| `com.mantis.service.SummaryReportTest` | 7 |
| `com.mantis.web.AgileHierarchyIntegrationTest` | 13 |
| `com.mantis.web.AgileReportIntegrationTest` | 2 |
| `com.mantis.web.BoardIntegrationTest` | 3 |
| `com.mantis.web.CustomDashboardIntegrationTest` | 5 |
| `com.mantis.web.ImportExportIntegrationTest` | 4 |
| `com.mantis.web.IssueFormIntegrationTest` | 20 |
| `com.mantis.web.KanbanEntitlementIntegrationTest` | 1 |
| `com.mantis.web.OrganizationManagementIntegrationTest` (new Step 5) | 4 |
| `com.mantis.web.OverviewIntegrationTest` | 9 |
| `com.mantis.web.ProjectFeaturesIntegrationTest` | 8 |
| `com.mantis.web.ProjectMethodologyIntegrationTest` | 11 |
| `com.mantis.web.SavedFilterIntegrationTest` | 5 |
| `com.mantis.web.SprintBacklogIntegrationTest` | 4 |
| `com.mantis.web.SprintEntitlementIntegrationTest` | 1 |
| `com.mantis.web.SummaryIntegrationTest` | 8 |
| **Total** | **184** |

The current Step 5 run includes 5 tests in `CustomDashboardIntegrationTest` (one added tenant-isolation test) and 4 tests in `OrganizationManagementIntegrationTest`.

Focused tenant/security command also passed: `mvn -B -ntp -f backend/pom.xml -Dtest=OrganizationAuthenticationIntegrationTest test` — **11 tests, 0 failures/errors/skipped**. It covers successful/rejected switching, multiple organizations, forged claim/header, revoked membership, expired JWT, disabled user, cross-organization project/issue access, scoped API tokens, platform-admin isolation, OWNER/ADMIN authority boundaries and cross-organization project inheritance.

New Step 2 H2 coverage (`OrganizationDomainIntegrationTest`): seeded administrator has explicit `platform_admin=true`, default-org OWNER membership and sample project attached to the default org; project/tag/custom-field names can repeat across organizations but duplicate within the same organization is rejected at DB constraints; transitional `organizationForUser` resolves default-org membership → single active membership → default org, and legacy high `access_level` alone does not grant platform admin. Existing integration tests constructing root entities directly were updated to set the default organization.

### 2.2 Real PostgreSQL integration/upgrade suite — PASSED (Phase 13 Step 2)

Exact Step 2 command used (disposable databases; exit 0):

```powershell
$env:PG_IT_URL='jdbc:postgresql://localhost:5432/mantis_pg_it'
$env:PG_IT_UPGRADE_URL='jdbc:postgresql://localhost:5432/mantis_pg_upgrade_it'
$env:PG_IT_USER='postgres'; $env:PG_IT_PASSWORD='root'
mvn -B -ntp -f backend/pom.xml -Ppostgres-it '-Dtest=OrganizationDomainIntegrationTest' '-Dit.test=PostgresIntegrationIT,PostgresUpgradeIT' verify
```

Result: **exit 0; BUILD SUCCESS; 3 `OrganizationDomainIntegrationTest` tests + 10 Failsafe PostgreSQL ITs (8 + 2), 0 failures/errors/skipped** against local **PostgreSQL 18.4** (disposable databases; dropped after verification). This is Phase 13 Step 2 evidence; PostgreSQL integration/upgrade tests were **not rerun for Step 3**. The ITs clean only their configured databases.

| IT class | Tests | What passed |
|---|---:|---|
| `com.mantis.postgres.PostgresIntegrationIT` | 8 | Fresh database cleaned and migrated via Flyway V1–V4 + Hibernate `ddl-auto=validate`; **34 `mantis_%` application tables**; default org (`slug=default`), explicit seeded `administrator` platform_admin=true and default-org OWNER membership; V4 constraints/FKs/indexes exist; per-org project/tag/custom-field uniqueness; membership role check and last-active-OWNER delete/demotion guard with multiple OWNERs allowed; JPA persistence of issue/attachment `bytea`/Agile event (with organization_id)/dashboard widget/import job; `/actuator/health` + correlation id + OpenAPI; login/JWT/authenticated metrics/projects; transaction rollback |
| `com.mantis.postgres.PostgresUpgradeIT` | 2 | Legacy Phase 11 fixture schema with Flyway V2 baseline/history and legacy rows (`legacy_admin` 90, `regular_user` 25, built-in `administrator` 90, project/issue/attachment bytes/tag/news/filter/API token/custom field/agile event/dashboard/import rows); startup applies V4 with `validate`; default org/backfill assertions (all rows attached, `legacy_admin`+`administrator` OWNER, regular MEMBER, only built-in `administrator` platform_admin, legacy admin not auto platform admin), IDs/counts/content preserved, repositories read back; second migrate (Flyway rerun/idempotence) passes |

Non-failing observations logged during the PostgreSQL run: Flyway emitted a warning that PostgreSQL 18.4 is newer than the tested/supported version; `PostgresUpgradeIT` logged `AuditBackfillRunner` warning `Phase 11 audit backfill could not run: Null value was assigned to a property [class com.mantis.domain.Project.viewState]...` for the legacy fixture's null `view_state` (tests passed; backfill handles/skips the row).

### 2.3 Production-profile live verification (PostgreSQL 18.4, Phase 12 historical / pre-V4) — PASSED THEN, NOT RERUN FOR STEP 2

- This section records Phase 12 verification at **V1–V3 (32 application tables)**. **V4 was not applied to the real `mantis` database and live prod-profile startup on V4 was not run.**

- Unsafe/empty production environment: backend failed closed before becoming healthy (missing DB URL resulted in datasource startup failure; explicit weak/default/placeholder/wildcard rejection is covered by `StartupSecurityValidatorTest`).
- Dedicated PostgreSQL role + strong DB password, JWT secret, admin password and explicit CORS:
  - `prod` startup succeeded, Flyway history had `1`, `2`, `3` all successful, 33 `public` tables (32 application tables + `flyway_schema_history`), 1 seeded administrator, 0 projects (`app.seed.sample-data=false`, no sample project).
  - Login worked; `/actuator/health` returned `UP` with non-empty `X-Correlation-Id`; `/v3/api-docs` returned OpenAPI `3.0.1` with 148 paths; `/actuator/metrics` returned `401` unauthenticated and `200` with administrator JWT.
  - Restart with a different `ADMIN_PASSWORD`: original password still logged in, new password returned `401` (no reset of existing admin password).
- Clone of the local pre-Phase-12 `mantis` database (baseline + V1 + V2; users 33, projects 1, bugs 35, notes 3, files 4): cloned to `mantis_phase12_upgrade`, started with `JPA_DDL_AUTO=validate`; Flyway applied V3 successfully, startup/login/issues API worked, and all counts remained identical (33 tables, 33 users, 1 project, 35 bugs, 3 notes, 4 files).

### 2.4 Backup/restore live verification (PostgreSQL 18.4, Phase 12 historical / pre-V4) — PASSED THEN, NOT RERUN FOR STEP 2

- `scripts/backup-postgres.sh backend/target/phase12-backup` produced a custom-format dump (~2.65 MB) and `.sha256`.
- `scripts/restore-postgres.sh <dump> mantis_restore_verify --yes` verified the checksum and restored into a fresh database.
- Source vs restored database matched: 33 tables, 4 Flyway history rows, 33 users, 1 project, 35 issues, 3 notes, 4 attachments and 2,491,700 attachment bytes (`octet_length(sum(content))`).

## 3. Frontend Tests, Build, and Browser Regression (Phase 12 evidence, not rerun for Step 3)

| Check | Command | Result |
|---|---|---|
| Node logic tests | `cd frontend && npm test` | **exit 0; 78 tests passed** across 9 `src/app/pages/*.logic.test.ts` files |
| Production build | `cd frontend && npm run build` | **exit 0**; Angular production build succeeded (initial bundle unchanged from baseline ~334.93 kB / 91.75 kB transfer; dashboard lazy chunk ~1.09 MB) |
| Package/backend artifact | `cd backend && mvn -q -DskipTests package` | **exit 0**; `target/mantis-backend-1.0.0.jar` (~80 MB) |
| Playwright Chromium | `cd frontend && npx playwright test --project=chromium` against packaged backend jar + PostgreSQL 18.4 database `mantis_e2e` (seed sample project, admin + reporter accounts) with Angular dev server auto-started by Playwright `webServer` | **exit 0; 40 passed, 5 skipped, 0 failed** (45 total) |

Playwright coverage in the passing Chromium run:

- `auth.spec.ts`: login page fields, disabled state, valid login, generic invalid credentials, reload session restore, logout/protected redirects.
- `responsive.spec.ts`: no horizontal overflow at 360–1920 px on login and authenticated shell/pages.
- `users.spec.ts`: administrator user list/create/update/delete/validation/deactivate-reactivate/RBAC/self-protection flows. Cell indices were updated to match the current table (the Projects column exists before Status/Last Visit). Five checks explicitly marked unsupported by the existing application remain skipped by design.
- `smoke.spec.ts` (new, replaces deleted `example.spec.ts`): unauthenticated root redirects to login; backend health + `X-Correlation-Id` + OpenAPI `/v3/api-docs` contract contains `/api/auth/login`; signed-in administrator can open Manage Projects and see Sample Project.

Testing adjustments and caveats:

- Earlier runs of the full 3-browser suite exposed stale expectations (users table column positions; smoke test scoping sample project to the Projects list rather than a hidden `<option>`), which were fixed. A later full 3-browser run had 4 failures (the same smoke locator across all three browsers plus one Firefox timing flake on the users page); after the final smoke fix the **Chromium** suite was rerun and passed 40/40 (5 skipped). Firefox/WebKit were **not rerun after the final fix**, so their final status is not claimed as verified.
- Playwright tests are pure browser E2E; there are still no Angular TestBed component specs.
- The Angular dev server `npm start` was used by Playwright `webServer`; the nginx production proxy was not browser-tested locally (Docker absent).

## 4. CI/CD Configuration

`.github/workflows/ci.yml` now triggers on pushes to `main`, `phase-2`, `phase-*`, `feature/**`, all pull requests, and manual dispatch:

| Job | Runs | Local equivalent verified? |
|---|---|---|
| `backend` | PostgreSQL 16 service; creates `mantis_it`/`mantis_it_upgrade`; JDK 17; `mvn -B -ntp -Ppostgres-it verify` | Step 2 commands verified locally with JDK 21 + PostgreSQL 18.4 on disposable DBs (historical 168 H2 tests; 10 PG ITs [8 fresh + 2 upgrade], plus 3/3 domain test in combined run). Step 3 full H2 count is 179; GitHub Actions/PG16/JDK17 not executed. |
| `frontend` | Node 20; `npm ci`; `npm test`; `npm run build` | `npm test` and `npm run build` verified locally (Node 22). |
| `e2e` | PostgreSQL 16 service; backend jar + seeded data; creates `e2e_reporter`; Node 20; Chromium install; `npx playwright test --project=chromium`; uploads report/backend log on failure | Equivalent Chromium suite verified locally (40 passed/5 skipped) with Java 21 + PostgreSQL 18.4; GitHub job not executed. |
| `importer` | Python 3.12; installs `pgserver psycopg2-binary pymysql`; `python -m unittest test_importer -v` | **Not run locally** (missing Python deps); not executed on GitHub Actions. |
| `docker` | Builds backend/frontend images; `docker compose config --quiet`; `docker compose up -d --build`; waits for backend health and frontend; verifies login through frontend nginx proxy; tears down | **Not run locally** (Docker absent); workflow not executed on GitHub Actions. |

`.github/workflows/release.yml` (new): on `v*` tags or manual dispatch, builds/pushes backend/frontend images to GHCR and creates a GitHub release with generated notes for tags. **Not executed.**

## 5. Verified vs Not Verified Summary

| Item | Status | Evidence / caveat |
|---|---|---|
| Backend H2 suite (184 tests / 27 classes) | Tested-verified | Clean run executed 2026-12-25 locally; includes 11 tenant authentication/security tests, 3 organization domain tests, dashboard sharing isolation and 4 organization management tests |
| Step 3 tenant context/JWT/API-token/project isolation tests | Tested-verified on H2 | `OrganizationAuthenticationIntegrationTest` 11/11; full H2 regression suite 179/179 |
| Real PostgreSQL V1–V4 Flyway fresh/upgrade ITs (10 tests) | Tested-verified | Executed 2026-12-25 locally on disposable PostgreSQL 18.4 DBs; 8 fresh (34 tables, `validate`, V4 guards) + 2 legacy upgrade/backfill/idempotence |
| Organization schema/domain foundation (Step 2) | Tested-verified (schema/domain only) | H2 domain tests + earlier real PG ITs; Step 3 did not rerun PostgreSQL |
| Step 4 selected remaining-module tenant checks | Implemented-not-fully-verified | Clean H2 suite 184/184; only dashboard sharing has a new explicit cross-org test; broader module-specific tenant cases and PostgreSQL remain unverified |
| Step 5 organization/member/platform APIs and client selection | Implemented-not-fully-verified | Focused suite 4/4 and clean H2 suite 184/184; PostgreSQL and frontend/browser verification were not run |
| Full SaaS tenant isolation | Not implemented | Central foundation and selected Step 4 paths exist; organization UI and full module isolation coverage remain |
| Phase 12 production profile fail-closed + strong startup + no admin reset | Tested-verified (Phase 12, V3-era) | Unit tests + live startup/restart on PostgreSQL 18.4; not rerun on V4 |
| V3 upgrade of cloned pre-Phase-12 database | Tested-verified (Phase 12, V3-era) | Counts preserved; validate passed; V4 not applied to real DB |
| Backup/restore scripts incl. attachment bytes & checksum | Tested-verified (Phase 12, V3-era) | Live PostgreSQL 18.4 dump/restore into fresh DB; not rerun after V4 |
| Frontend logic tests (78) and production build | Tested-verified (Phase 12) | Executed previously; not rerun for Step 3 |
| Playwright Chromium suite (40 passed, 5 intentional skips) | Tested-verified (Phase 12) | Real backend jar + PostgreSQL 18.4; Angular dev server; not rerun for Step 3 |
| OpenAPI `/v3/api-docs`, Actuator health/info/metrics auth boundary, correlation header | Tested-verified | Live Phase 12 startup + ITs + unit tests; `/actuator/info` and Swagger UI page not individually asserted |
| Generic 500 redaction / 413 handling | Implemented-not-fully-verified | Code/config exists; no dedicated test executed for the generic 500 body |
| Dockerfiles, compose full stack, nginx proxy runtime | Implemented-not-fully-verified / blocked locally | Docker unavailable; CI job unexecuted |
| GitHub Actions CI and release workflows | Implemented-not-fully-verified | YAML added/updated; not run on GitHub |
| Importer PostgreSQL/MySQL tests | Not verified / blocked locally | Missing Python deps (`pgserver`, etc.); MySQL not in CI; V4 org-column compatibility unverified |
| Playwright Firefox/WebKit final rerun | Not verified | Intermediate runs executed; final Phase 12 suite only Chromium |
| PostgreSQL 16 / JDK 17 / Node 20 exact runtime | Not verified locally | Local versions differ; CI configured for those versions |
| V4 on real `mantis` DB / live prod / PG16 | Not verified | Only disposable local PostgreSQL 18.4 IT DBs exercised |
| Real SMTP delivery, A/A+ accessibility audit, load/concurrency | Not verified | Out of scope / no test infrastructure |

## 6. Not Run in This Review (Do Not Treat as Verified)

| Suite / check | Location | Why not run / caveat | Status label |
|---|---|---|---|
| Python importer PostgreSQL test | `tools/tests/test_importer.py` | `pgserver`/deps absent locally; CI job defined | `NEEDS INVESTIGATION` |
| Python importer MySQL test | `tools/tests/test_importer_mysql.py` | Requires local `mysqld`; not in CI | `NEEDS INVESTIGATION` |
| Docker image builds/compose stack/nginx runtime | `backend/Dockerfile`, `frontend/Dockerfile`, `docker-compose.yml` | Docker CLI/engine unavailable locally; CI job unexecuted | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| GitHub Actions workflows | `.github/workflows/ci.yml`, `release.yml` | Not executed on GitHub in this phase | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| Real SMTP/email delivery | `MailDispatcher`, `NotificationService` | Mail disabled by default/tests | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| API request logging | `ApiRequestFilter` | No dedicated test; default disabled | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| Bulk issue/project actions, move/copy, news, time tracking, notifications | Services/controllers exist | No dedicated test class observed | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| Frontend broader pages/dashboards/import-export/time-report UI | `frontend/src/app/**` | Logic tests + build only for most pages; browser coverage is auth/responsive/users/projects smoke | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| Java 17 runtime locally | `pom.xml` / CI | Local runtime Java 21; target 17; CI uses 17 but unexecuted | `NEEDS INVESTIGATION` |
| V4 upgrade of real `mantis` / prod profile live startup | `application-prod.yml`, V4 migration | Only disposable PG18.4 IT DBs exercised; PG16/CI pending; legacy fixture logged non-failing `AuditBackfillRunner` null `view_state` warning | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| Remaining all-module tenant scoping and organization UI | Later Phase 13 steps | Steps 3–5 provide central security, organization APIs and client selection; complete SaaS tenant isolation is not yet implemented | `PARTIALLY_IMPLEMENTED` |
| Importer compatibility with V4 schema | `tools/import_mantis.py` | Not run or updated for NOT NULL `organization_id`; Python deps absent | `NEEDS INVESTIGATION` |

## 7. Commands Used for This Evidence

```powershell
# Current backend unit/H2 (executed 2026-12-25: 184 tests / 27 classes)
mvn -B -ntp -f backend/pom.xml test

# Step 2 domain tests + real PostgreSQL ITs on disposable DBs (executed 2026-12-25: 3 + 10 passed)
$env:PG_IT_URL='jdbc:postgresql://localhost:5432/mantis_pg_it'
$env:PG_IT_UPGRADE_URL='jdbc:postgresql://localhost:5432/mantis_pg_upgrade_it'
$env:PG_IT_USER='postgres'; $env:PG_IT_PASSWORD='root'
mvn -B -ntp -f backend/pom.xml -Ppostgres-it '-Dtest=OrganizationDomainIntegrationTest' '-Dit.test=PostgresIntegrationIT,PostgresUpgradeIT' verify

# Backend jar (Phase 12)
mvn -q -DskipTests package

# Frontend (Phase 12; not rerun for Step 3)
cd frontend
npm test
npm run build
npx playwright test --project=chromium

# Backup/restore (Phase 12; not rerun after V4)
DB_NAME=mantis_phase12_upgrade scripts/backup-postgres.sh backend/target/phase12-backup
scripts/restore-postgres.sh backend/target/phase12-backup/<dump-file> mantis_restore_verify --yes
```

When future checks are run, record date, branch/commit/working-tree state, runtime versions, DB engine/version, Flyway state, and exact counts. Do not reuse stale surefire/failsafe artifacts.
