# Project Status, Conflicts, Gaps & Questions

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [FEATURES.md](FEATURES.md) · [TESTING.md](TESTING.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [DATABASE.md](DATABASE.md) · [API.md](API.md) · [PRODUCTION_RUNBOOK.md](../PRODUCTION_RUNBOOK.md)

**Snapshot:** 2026-12-24, Phase 12 working tree (uncommitted) on top of branch `feature/phase-11-project-controls`, base revision `ecc0638` (`Update gitignore formatting`).

## 1. Status Labels Used

Primary vocabulary from [BUGTRACKER_AI_SKILL.md](../../BUGTRACKER_AI_SKILL.md#7-status-vocabulary-and-high-level-snapshot):

| Label | Meaning |
|---|---|
| `IMPLEMENTED_AND_TESTED` | Code/config exists and passed automated tests/live checks executed during this verification (state the environment/caveat). |
| `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Code/config/docs exist but runtime/CI/real-environment coverage was not executed or is partial. |
| `PARTIALLY_IMPLEMENTED` | Only a subset of target behavior exists or was executed. |
| `NOT_IMPLEMENTED` | Absent in source/config/docs. |
| `NEEDS_INVESTIGATION` | Conflicting docs, requires runtime verification, or evidence insufficient. |
| `IMPLEMENTED` | Code exists and was inspected; no direct executed test or not enough evidence for stronger label. |

Phase 12 final-report mapping: `IMPLEMENTED_AND_TESTED` → **tested-verified** (with noted environment); `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` / `IMPLEMENTED` → **implemented-not-fully-verified**; `PARTIALLY_IMPLEMENTED` / `NOT_IMPLEMENTED` → **not implemented (full scope)**; environment blockers such as missing Docker/Python deps → **blocked locally**.

## 2. High-Level Project Status

**Overall:** Phase 1–11 application features remain intact and the H2 suite passes (165 tests). Phase 12 production-readiness works are implemented: prod config fail-fast guard, complete Flyway V3 schema baseline with real PostgreSQL fresh/upgrade verification (PostgreSQL 18.4 local; CI target 16), full Docker Compose definition, health/metrics/OpenAPI/correlation, Playwright Chromium browser suite, CI/release workflows, and backup/restore scripts. Local blockers: Docker engine unavailable (Docker runtime unverified), importer Python deps missing (importer tests unverified), and GitHub Actions workflows not executed. Changes are uncommitted.

| Area | Status | Basis / caveat |
|---|---|---|
| Core issue tracking (auth/JWT, users/projects/members, issues/notes/files/history/relations/tags/monitors, visibility/workflow) | `IMPLEMENTED_AND_TESTED` | Backend H2 tests + Chromium auth/users/projects smoke + PostgreSQL ITs for persistence/constraints; many UI pages beyond tested flows still lack E2E. |
| Login throttle and API token auth/revocation | `IMPLEMENTED_AND_TESTED` | `LoginThrottleTest` (16), `ApiCompatibilityIntegrationTest`, `ApiDisabledIntegrationTest`; throttle/limiter are in-memory per instance. |
| Project hierarchy/inheritance, methodology, editions/entitlements | `IMPLEMENTED_AND_TESTED` | `ProjectMethodologyIntegrationTest`, `EntitlementServiceTest`, `SprintEntitlementIntegrationTest`, `KanbanEntitlementIntegrationTest`. |
| Agile hierarchy/backlog/sprints/boards/reports + append-only reporting ledger | `IMPLEMENTED_AND_TESTED` | H2 tests + real PostgreSQL IT persistence/upgrade coverage for Agile events. |
| Saved filters/advanced query engine, custom fields/rules | `IMPLEMENTED_AND_TESTED` | `SavedFilterIntegrationTest`, `ProjectFeaturesIntegrationTest`, `CustomDashboardIntegrationTest`, `AgileHierarchyIntegrationTest`, frontend logic tests. |
| Phase 11 project config, bug aging, audit timestamps/backfill, dashboards/widgets, XLSX import/export | `IMPLEMENTED_AND_TESTED` | H2 tests + PostgreSQL IT rows preserved/persisted; full UI E2E not run. |
| Overview/My View/Roadmap/Changelog/Summary/release notes/status categories | `IMPLEMENTED_AND_TESTED` | `OverviewIntegrationTest` (9), `SummaryIntegrationTest` (8), `ReleaseNotesTest` (8), `SummaryReportTest` (7), `StatusCategoryServiceTest` (3). |
| Mantis-compatible REST subset + tokens/switches/rate limit | `IMPLEMENTED_AND_TESTED` | `ApiCompatibilityIntegrationTest` (23), `ApiDisabledIntegrationTest` (3), `ApiRateLimitIntegrationTest` (1); full MantisBT parity not implemented. |
| SOAP MantisConnect-style subset + WSDL + XML hardening | `PARTIALLY_IMPLEMENTED` | Supported 10 operations tested; not full MantisConnect parity. |
| Frontend logic helpers and production build | `IMPLEMENTED_AND_TESTED` | `npm test` 78 passed; `npm run build` succeeded. |
| Playwright browser regression (Chromium) | `IMPLEMENTED_AND_TESTED` | Real backend jar + PostgreSQL 18.4 + Angular dev server: **40 passed, 5 intentional skips, 0 failed**. Covers auth, responsive overflow, users management/RBAC, projects smoke, health/OpenAPI smoke. Firefox/WebKit not rerun after final fix; nginx production runtime not browser-tested. |
| Production profile (`application-prod.yml`), secret/startup guard, `ddl-auto=validate`, sample data off | `IMPLEMENTED_AND_TESTED` | `StartupSecurityValidatorTest` (4) + `CorrelationIdFilterTest` (2); live prod startup rejected missing env and accepted strong env on PostgreSQL 18.4; restart did not reset admin password. |
| Flyway complete schema baseline (`V3`) + real PostgreSQL fresh/upgrade | `IMPLEMENTED_AND_TESTED` | `PostgresIntegrationIT` (4) + `PostgresUpgradeIT` (2) pass on PostgreSQL 18.4; cloned pre-Phase-12 `mantis` DB upgraded with `validate`, all counts preserved. PostgreSQL 16/CI and Java 17 not executed locally. |
| Actuator health/info/metrics + OpenAPI/Swagger + correlation ID | `IMPLEMENTED_AND_TESTED` | Live `/actuator/health` UP + non-empty `X-Correlation-Id`; `/actuator/metrics` 401 unauthenticated/200 authenticated; `/v3/api-docs` OpenAPI 3.0.1 with 148 paths; correlation unit tests. `/actuator/info` and Swagger UI HTML not individually asserted. |
| Error response hardening (generic 500, 413 upload, prod error details hidden) | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Code/config inspected and compiles; existing error-path tests pass; no dedicated live test asserting generic 500 body/413 response. |
| Full Docker Compose stack + backend/frontend Dockerfiles + `.dockerignore` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Files implemented (backend non-root + healthcheck, frontend healthcheck, compose 3 services + healthchecks + `.env.example`); **Docker not installed locally**, no build/compose run; CI docker job unexecuted. |
| CI workflow (backend PG ITs, frontend tests/build, Playwright Chromium, importer PG, Docker compose smoke) | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | `.github/workflows/ci.yml` updated; backend/frontend/Playwright commands verified locally in equivalent form; workflow not executed on GitHub; docker/importer jobs blocked locally. |
| Release workflow (GHCR images + GitHub release) | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | `.github/workflows/release.yml` created; never executed. |
| Backup/restore scripts | `IMPLEMENTED_AND_TESTED` | Real PostgreSQL 18.4 dump (~2.65 MB) + checksum verified; restore into fresh DB reproduced tables/Flyway history/row counts/attachment bytes (2,491,700 bytes). External scheduling is deployment responsibility. |
| Production runbook / release procedure docs | `IMPLEMENTED` | `docs/PRODUCTION_RUNBOOK.md` added; deployment/release execution on real infrastructure still pending. |
| Python importer tooling | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Code/tests exist; **not run** locally due missing `pgserver`/`psycopg2`/`pymysql`; CI defines PostgreSQL-source importer job; MySQL test requires local `mysqld` and is not in CI. |
| Bulk issue actions, move/copy, bulk project setup, news, time tracking, notifications | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Services/controllers/UI exist; no dedicated current backend tests; SMTP not executed. |
| API request logging | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Code/config exists; default disabled; no test observed. |
| Generic `AUTOMATION` behavior | `NOT_IMPLEMENTED` | Only a PREMIUM entitlement flag exists (`EntitlementServiceTest` covers flag). |
| Full MantisBT 2.28.4 parity (LDAP, plugins, RSS, localization, full REST/SOAP, sponsorship, wiki) | `PARTIALLY_IMPLEMENTED` / `NOT_IMPLEMENTED` | Core tracker/Agile/dashboards/import-export/compatibility subset exist; parity items absent. |
| Refresh-token/JWT revocation; shared rate limiter/throttle store; Prometheus endpoint | `NOT_IMPLEMENTED` | JWT stateless 480-min; API tokens revocable; limiters in-memory per instance; Actuator JSON metrics only. |

## 3. Existing Documentation Status (Updated in Phase 12)

| Document | State after Phase 12 | Notes |
|---|---|---|
| `README.md` | Updated top/run/deployment/testing/important notes | Removed stale "backend could not compile", "ddl-auto=update only", outdated "NOT migrated" list and old test counts; links to runbook and `docs/ai/`. |
| `docs/PRODUCTION_RUNBOOK.md` | Added | Deployment, required prod env, migration/upgrade, observability, backup/restore, release/rollback. |
| `docs/API_COMPATIBILITY.md` | Targeted updates | Updated test counts/schema guidance/env limitations; REST/SOAP scope remains a subset. |
| `docs/PHASE3_PLAN.md` | Marked historical at top | Retained as a 2026-11-21 proposal/baseline; some checked Sprint 0 claims were not present at Phase 12 start and are superseded by current docs. |
| `docs/api-compatibility-analysis.md` | Historical pre-implementation analysis | Retained as background only. |
| `docs/ai/*.md`, `BUGTRACKER_AI_SKILL.md` | Updated to Phase 12 evidence | Current source/config/migrations/tests remain authoritative. |

Remaining stale/conflicting prose: historical entries inside `docs/PHASE3_PLAN.md` progress logs and `docs/api-compatibility-analysis.md` describe earlier snapshots; `tools/IMPORT.md` historical 43-test/50k-scale claims were not rerun in Phase 12. Always prefer current source plus `docs/ai/TESTING.md`.

## 4. Gaps, Risks and Unresolved Questions

| # | Gap / Risk | Evidence | Status / Needed action |
|---|---|---|---|
| 1 | Docker runtime not executed | Docker CLI/Compose/engine absent locally | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED`; run `docker compose up -d --build` smoke in CI or on a Docker host; verify nginx proxy, healthchecks, backend prod startup with `.env` values. |
| 2 | CI/release workflows not executed | Local only edits; no GitHub Actions run captured | Trigger CI on branch/PR; verify JDK 17, Node 20, PostgreSQL 16 service, Playwright job, importer deps, Docker job, then release tag workflow. |
| 3 | PostgreSQL version gap | Verified locally on 18.4; compose/CI target 16 | CI service uses PostgreSQL 16; run it before relying on exact PG16 behavior. JetBrains/other upgrade path not exhaustive. |
| 4 | Java 17 runtime not exercised locally | Local runtime 21.0.11; Maven target 17; CI JDK 17 | Verify CI backend/e2e jobs on JDK 17. |
| 5 | Importer Python tests locally blocked | `pgserver`/`psycopg2`/`pymysql` missing; MySQL test needs `mysqld` | Run in CI/local with deps; decide whether MySQL-source importer gets dedicated CI coverage. |
| 6 | Playwright final run Chromium only | Earlier 3-browser run exposed stale expectations; one Firefox timing flake; only Chromium rerun after final fix | Rerun Firefox/WebKit if cross-browser guarantee is required; consider timeout/worker tuning for CI. |
| 7 | Broader UI E2E/accessibility missing | Playwright covers auth/responsive/users/projects smoke; most pages only logic tests/build | Add E2E/component coverage for issues/Agile/dashboards/import-export/time report; run accessibility audit. |
| 8 | Generic error/413 live assertion missing | `ApiExceptionHandler` implemented; no live dedicated assertion | Add tests for unexpected 500 body redaction and oversized multipart 413 if required. |
| 9 | In-memory security controls | Login throttle and API rate limit are per-instance/in-memory | For multi-instance deployment use shared store/API gateway; documented as limitation. |
| 10 | No refresh tokens/JWT revocation | Stateless JWT 480-min; API tokens revocable | Consider shorter expiry/rotation/revocation strategy for hardened deployments. |
| 11 | No Prometheus registry/structured JSON logging | Actuator JSON metrics; log pattern includes correlation ID | Add Micrometer Prometheus/OTel/JSON logging only if monitoring stack requires it. |
| 12 | SMTP/mail unverified | Disabled by default/tests; `MAIL_HEALTH_ENABLED=false` by default | Configure SMTP in staging and verify delivery/health behavior. |
| 13 | Notifications/time tracking/bulk/move/copy/bulk project/news lack dedicated tests | Services/UI exist; no named current test classes | Add tests before high-risk changes. |
| 14 | Full MantisBT parity incomplete | Compatibility layer is a tested subset; LDAP/plugins/RSS/localization etc. absent | Confirm integration contract before claiming drop-in replacement. |
| 15 | `AUTOMATION` entitlement flag without engine | Only flag in PREMIUM edition | Clarify product requirement; implement or document flag meaning. |
| 16 | Backup scheduling/retention not built-in | Scripts + runbook only; external scheduling | Configure cron/backup service and periodically restore-test; test retention/offsite storage. |

### Open Questions for Maintainers

1. Which deployment target is authoritative for release gates: GitHub Actions Docker Compose smoke on PostgreSQL 16, or a specific managed PostgreSQL version?
2. Should Firefox/WebKit Playwright projects be required in CI, or is Chromium the supported automation target?
3. Should MySQL-source importer tests be added to CI via a MySQL service container?
4. Are refresh-token/revocation, shared rate-limit/throttle storage, and Prometheus/OTel metrics required for the next release?
5. Should broader browser E2E coverage (issues/Agile/dashboards/import-export/time report) be the next phase priority?
6. Is `AUTOMATION` an active product requirement or only a pricing placeholder?

## 5. Inspected/Changed Areas (Phase 12 Evidence Basis)

- **Backend config/security:** `application.yml`, new `application-prod.yml`, `StartupSecurityValidator`, `CorrelationIdFilter`, `OpenApiConfig`, `SecurityConfig`, `DataSeeder`, `ApiExceptionHandler`, `pom.xml` (Actuator, springdoc 2.6.0, failsafe `postgres-it` profile).
- **Migrations/tests:** `V3__phase12_complete_schema_baseline.sql`; new tests `StartupSecurityValidatorTest`, `CorrelationIdFilterTest`, `PostgresIntegrationIT`, `PostgresUpgradeIT`, `PostgresTestSupport`, `legacy-phase11-schema.sql`.
- **Frontend/deploy/CI:** `frontend/playwright.config.ts` (`webServer`, reporters), `frontend/package.json` e2e scripts, `frontend/tests/smoke.spec.ts` added, `frontend/tests/users.spec.ts` columns corrected, `frontend/tests/example.spec.ts` removed, `frontend/Dockerfile` healthcheck, `frontend/nginx.conf` correlation header, `backend/Dockerfile` + `.dockerignore`, `frontend/.dockerignore`, `docker-compose.yml`, `.env.example`, `.github/workflows/ci.yml`, new `.github/workflows/release.yml`, `scripts/backup-postgres.sh`, `scripts/restore-postgres.sh`.
- **Docs:** `BUGTRACKER_AI_SKILL.md`, `docs/ai/*.md`, `README.md`, `docs/PRODUCTION_RUNBOOK.md`, targeted updates to `docs/API_COMPATIBILITY.md`, historical note in `docs/PHASE3_PLAN.md`.
- **Preserved user work:** pre-existing untracked `frontend/package-lock.json.backup` and `frontend/package.json.backup` were not modified or deleted; documentation-only baseline files from earlier in Phase 12 were finalized rather than discarded.

**Uncommitted-state confirmation:** All Phase 12 changes are left uncommitted for user review, as requested; no commit was created.
