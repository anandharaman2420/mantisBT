# Testing & Verification Evidence

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [STATUS.md](STATUS.md) · [FEATURES.md](FEATURES.md) · [API.md](API.md) · [FRONTEND.md](FRONTEND.md) · [PRODUCTION_RUNBOOK.md](../PRODUCTION_RUNBOOK.md)

**Evidence snapshot:** 2026-12-24, Phase 12 working tree on top of branch `feature/phase-11-project-controls`, base revision `ecc0638` (`Update gitignore formatting`). Changes are uncommitted.  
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

### 2.1 H2 / unit + Spring-context suite — PASSED

Commands (both executed successfully):

```powershell
cd backend
mvn -q test
mvn -B -ntp -Ppostgres-it verify   # runs this suite plus the Failsafe PostgreSQL ITs
```

Result: **exit 0; 24 test classes, 165 tests, 0 failures, 0 errors, 0 skipped** on H2 in-memory PostgreSQL mode (`application-test.yml`; Flyway disabled, `ddl-auto=create-drop`).

| Test class | Tests |
|---|---:|
| `com.mantis.api.ApiCompatibilityIntegrationTest` | 23 |
| `com.mantis.api.ApiDisabledIntegrationTest` | 3 |
| `com.mantis.api.ApiRateLimitIntegrationTest` | 1 |
| `com.mantis.config.CorrelationIdFilterTest` (new Phase 12) | 2 |
| `com.mantis.config.StartupSecurityValidatorTest` (new Phase 12) | 4 |
| `com.mantis.security.LoginThrottleTest` | 16 |
| `com.mantis.service.EntitlementServiceTest` | 5 |
| `com.mantis.service.ReleaseNotesTest` | 8 |
| `com.mantis.service.StatusCategoryServiceTest` | 3 |
| `com.mantis.service.SummaryReportTest` | 7 |
| `com.mantis.web.AgileHierarchyIntegrationTest` | 13 |
| `com.mantis.web.AgileReportIntegrationTest` | 2 |
| `com.mantis.web.BoardIntegrationTest` | 3 |
| `com.mantis.web.CustomDashboardIntegrationTest` | 4 |
| `com.mantis.web.ImportExportIntegrationTest` | 4 |
| `com.mantis.web.IssueFormIntegrationTest` | 20 |
| `com.mantis.web.KanbanEntitlementIntegrationTest` | 1 |
| `com.mantis.web.OverviewIntegrationTest` | 9 |
| `com.mantis.web.ProjectFeaturesIntegrationTest` | 8 |
| `com.mantis.web.ProjectMethodologyIntegrationTest` | 11 |
| `com.mantis.web.SavedFilterIntegrationTest` | 5 |
| `com.mantis.web.SprintBacklogIntegrationTest` | 4 |
| `com.mantis.web.SprintEntitlementIntegrationTest` | 1 |
| `com.mantis.web.SummaryIntegrationTest` | 8 |
| **Total** | **165** |

New Phase 12 coverage: `StartupSecurityValidatorTest` rejects weak/default/placeholder secrets and wildcard CORS while accepting strong production values and ignoring non-prod profiles; `CorrelationIdFilterTest` covers generation/passthrough and safe header handling.

### 2.2 Real PostgreSQL integration/upgrade suite — PASSED

Exact command (matches CI backend job):

```powershell
cd backend
$env:PG_IT_URL='jdbc:postgresql://localhost:5432/mantis_it'
$env:PG_IT_UPGRADE_URL='jdbc:postgresql://localhost:5432/mantis_it_upgrade'
$env:PG_IT_USER='postgres'; $env:PG_IT_PASSWORD='root'
mvn -B -ntp -Ppostgres-it verify
```

Result: **exit 0; BUILD SUCCESS; 165 Surefire unit/H2 tests + 6 Failsafe PostgreSQL ITs, all passed** against local **PostgreSQL 18.4** (disposable databases `mantis_it` and `mantis_it_upgrade`; the ITs clean only their configured databases).

| IT class | Tests | What passed |
|---|---:|---|
| `com.mantis.postgres.PostgresIntegrationIT` | 4 | Fresh database cleaned and migrated via Flyway V1–V3 + Hibernate `validate`; 32 application tables present; `/actuator/health` + `X-Correlation-Id` + OpenAPI; login/JWT/authenticated actuator metrics/projects; JPA persistence of issue, attachment `bytea`, Agile event, dashboard widget, import job; unique constraint + transaction rollback |
| `com.mantis.postgres.PostgresUpgradeIT` | 2 | Legacy Phase 11 Hibernate schema fixture with Flyway V2 baseline/history and legacy rows (including attachment bytes, Agile/dashboard/import/custom-field/issue rows); startup applies V3 with `validate`; data/counts preserved and repositories read it back; second migrate is idempotent |

### 2.3 Production-profile live verification (PostgreSQL 18.4) — PASSED

- Unsafe/empty production environment: backend failed closed before becoming healthy (missing DB URL resulted in datasource startup failure; explicit weak/default/placeholder/wildcard rejection is covered by `StartupSecurityValidatorTest`).
- Dedicated PostgreSQL role + strong DB password, JWT secret, admin password and explicit CORS:
  - `prod` startup succeeded, Flyway history had `1`, `2`, `3` all successful, 33 `public` tables (32 application tables + `flyway_schema_history`), 1 seeded administrator, 0 projects (`app.seed.sample-data=false`, no sample project).
  - Login worked; `/actuator/health` returned `UP` with non-empty `X-Correlation-Id`; `/v3/api-docs` returned OpenAPI `3.0.1` with 148 paths; `/actuator/metrics` returned `401` unauthenticated and `200` with administrator JWT.
  - Restart with a different `ADMIN_PASSWORD`: original password still logged in, new password returned `401` (no reset of existing admin password).
- Clone of the local pre-Phase-12 `mantis` database (baseline + V1 + V2; users 33, projects 1, bugs 35, notes 3, files 4): cloned to `mantis_phase12_upgrade`, started with `JPA_DDL_AUTO=validate`; Flyway applied V3 successfully, startup/login/issues API worked, and all counts remained identical (33 tables, 33 users, 1 project, 35 bugs, 3 notes, 4 files).

### 2.4 Backup/restore live verification (PostgreSQL 18.4) — PASSED

- `scripts/backup-postgres.sh backend/target/phase12-backup` produced a custom-format dump (~2.65 MB) and `.sha256`.
- `scripts/restore-postgres.sh <dump> mantis_restore_verify --yes` verified the checksum and restored into a fresh database.
- Source vs restored database matched: 33 tables, 4 Flyway history rows, 33 users, 1 project, 35 issues, 3 notes, 4 attachments and 2,491,700 attachment bytes (`octet_length(sum(content))`).

## 3. Frontend Tests, Build, and Browser Regression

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
| `backend` | PostgreSQL 16 service; creates `mantis_it`/`mantis_it_upgrade`; JDK 17; `mvn -B -ntp -Ppostgres-it verify` | Commands verified locally with JDK 21 + PostgreSQL 18.4 (same 165 + 6 tests). GitHub Actions/PG16/JDK17 not executed. |
| `frontend` | Node 20; `npm ci`; `npm test`; `npm run build` | `npm test` and `npm run build` verified locally (Node 22). |
| `e2e` | PostgreSQL 16 service; backend jar + seeded data; creates `e2e_reporter`; Node 20; Chromium install; `npx playwright test --project=chromium`; uploads report/backend log on failure | Equivalent Chromium suite verified locally (40 passed/5 skipped) with Java 21 + PostgreSQL 18.4; GitHub job not executed. |
| `importer` | Python 3.12; installs `pgserver psycopg2-binary pymysql`; `python -m unittest test_importer -v` | **Not run locally** (missing Python deps); not executed on GitHub Actions. |
| `docker` | Builds backend/frontend images; `docker compose config --quiet`; `docker compose up -d --build`; waits for backend health and frontend; verifies login through frontend nginx proxy; tears down | **Not run locally** (Docker absent); workflow not executed on GitHub Actions. |

`.github/workflows/release.yml` (new): on `v*` tags or manual dispatch, builds/pushes backend/frontend images to GHCR and creates a GitHub release with generated notes for tags. **Not executed.**

## 5. Verified vs Not Verified Summary

| Item | Status | Evidence / caveat |
|---|---|---|
| Backend H2 suite (165 tests) | Tested-verified | Executed locally, fresh reports |
| Real PostgreSQL Flyway fresh/upgrade ITs (6 tests) | Tested-verified | Executed locally on PostgreSQL 18.4 |
| Prod profile fail-closed + strong startup + no admin reset | Tested-verified | Unit tests + live startup/restart; PostgreSQL 18.4 |
| V3 upgrade of cloned pre-Phase-12 database | Tested-verified | Counts preserved; validate passed |
| Backup/restore scripts incl. attachment bytes & checksum | Tested-verified | Live PostgreSQL 18.4 dump/restore into fresh DB |
| Frontend logic tests (78) and production build | Tested-verified | Executed locally |
| Playwright Chromium suite (40 passed, 5 intentional skips) | Tested-verified | Real backend jar + PostgreSQL 18.4; Angular dev server |
| OpenAPI `/v3/api-docs`, Actuator health/info/metrics auth boundary, correlation header | Tested-verified | Live prod startup + ITs + unit test; `/actuator/info` and Swagger UI page not individually asserted |
| Generic 500 redaction / 413 handling | Implemented-not-fully-verified | Code/config exists; no dedicated test executed for the generic 500 body |
| Dockerfiles, compose full stack, nginx proxy runtime | Implemented-not-fully-verified / blocked locally | Docker unavailable; CI job unexecuted |
| GitHub Actions CI and release workflows | Implemented-not-fully-verified | YAML added/updated; not run on GitHub |
| Importer PostgreSQL/MySQL tests | Not verified / blocked locally | Missing Python deps (`pgserver`, etc.); MySQL not in CI |
| Playwright Firefox/WebKit final rerun | Not verified | Intermediate runs executed; final suite only Chromium |
| PostgreSQL 16 / JDK 17 / Node 20 exact runtime | Not verified locally | Local versions differ; CI configured for those versions |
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

## 7. Commands Used for This Evidence

```powershell
# Backend unit/H2
cd backend
mvn -B -ntp test

# Backend unit + real PostgreSQL ITs
$env:PG_IT_URL='jdbc:postgresql://localhost:5432/mantis_it'
$env:PG_IT_UPGRADE_URL='jdbc:postgresql://localhost:5432/mantis_it_upgrade'
$env:PG_IT_USER='postgres'; $env:PG_IT_PASSWORD='root'
mvn -B -ntp -Ppostgres-it verify

# Backend jar
mvn -q -DskipTests package

# Frontend
cd ..\frontend
npm test
npm run build
npx playwright test --project=chromium

# Backup/restore (Git Bash + PostgreSQL client tools on PATH)
DB_NAME=mantis_phase12_upgrade scripts/backup-postgres.sh backend/target/phase12-backup
scripts/restore-postgres.sh backend/target/phase12-backup/<dump-file> mantis_restore_verify --yes
```

When future checks are run, record date, branch/commit/working-tree state, runtime versions, DB engine/version, Flyway state, and exact counts. Do not reuse stale surefire/failsafe artifacts.
