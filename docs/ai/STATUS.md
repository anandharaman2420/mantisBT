# Project Status, Conflicts, Gaps & Questions

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [FEATURES.md](FEATURES.md) · [TESTING.md](TESTING.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [DATABASE.md](DATABASE.md) · [API.md](API.md) · [PRODUCTION_RUNBOOK.md](../PRODUCTION_RUNBOOK.md)

**Snapshot:** 2026-12-25, Phase 13 Step 5 implementation and H2 verification on branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a115ec34c170e4e7f63d8b65b0b8ee4ec7d` (`feat(phase-12): complete production readiness and reliability`). Existing Step 2–4 edits and untracked files remain preserved.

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

**Overall:** Phase 1–12 application features are committed at starting HEAD `8a7a6a1` and remain intact. Step 5 adds tenant organization and membership APIs, platform metadata administration, and REST/SOAP organization selection behavior. The focused management suite passed 4/4 and a clean full H2 backend suite passed 184/184 across 27 classes. **Phase 13 is not complete and full SaaS tenant isolation is not claimed.** Organization UI remains Step 6 scope. PostgreSQL was not rerun; V4 was not applied to the real local `mantis` DB or verified in live prod startup. Phase 12 blockers remain: Docker engine unavailable, importer Python deps missing, GitHub Actions workflows not executed.

| Area | Status | Basis / caveat |
|---|---|---|
| **Phase 13 Step 2 organization schema/domain foundation (V4)** | `IMPLEMENTED_AND_TESTED` | `OrganizationDomainIntegrationTest` (3) + current full H2 suite 184/184; earlier real PostgreSQL 18.4 disposable-DB ITs: `PostgresIntegrationIT` 8/8 + `PostgresUpgradeIT` 2/2. PostgreSQL was not rerun for Steps 3–5. V4 not applied to real `mantis` DB. |
| **Phase 13 Step 3 central tenant/security foundation** | `IMPLEMENTED_AND_TESTED` | `OrganizationAuthenticationIntegrationTest` 11/11 + full H2 suite 179/179. Validated request identity, claimless single-membership compatibility, JWT switching/revocation, org-scoped tokens, OWNER/ADMIN vs MEMBER/project roles, platform-admin isolation, and selected web project/issue isolation. Not a claim of full application tenant isolation. |
| **Phase 13 Step 4 tenant isolation across remaining modules** | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Ownership checks added across selected Agile, dashboard, import/export, bulk, and notification paths; clean H2 suite passed 180/180 and `CustomDashboardIntegrationTest` passed 5/5 including same-org success and cross-org share rejection. Broader per-module tenant tests and PostgreSQL verification were not run. |
| **Phase 13 Step 5 organization APIs, membership, platform admin and client selection** | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Organization/member/platform controllers and validated SOAP selection added; focused H2 suite passed 4/4 and clean full H2 suite passed 184/184 across 27 classes. PostgreSQL and frontend verification were not run for Step 5. |
| **Remaining Phase 13 scope (all-module tenant scoping and organization UI)** | `PARTIALLY_IMPLEMENTED` | Selected Step 4 paths and Step 5 APIs/client selection are implemented, but module-specific isolation coverage is incomplete. Angular organization UI remains later scope. |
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
| Flyway schema baseline (`V3`) + organization migration (`V4`) + real PostgreSQL fresh/upgrade | `IMPLEMENTED_AND_TESTED` | Step 2 on PostgreSQL 18.4 disposable DBs: `PostgresIntegrationIT` (8) + `PostgresUpgradeIT` (2) pass incl. Hibernate `validate`, 34 `mantis_%` tables, legacy backfill/data preservation/idempotence. Phase 12 live prod/cloned V3 upgrade/backup checks remain historical evidence (V3-era); PostgreSQL 16/CI and Java 17 not executed locally. |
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

## 3. Existing Documentation Status (Updated for Phase 13 Step 5)

| Document | State after Step 2 | Notes |
|---|---|---|
| `README.md` | Phase 12 updates | Deployment/testing notes; Phase 12 descriptions; no Step 2 claim. |
| `docs/PRODUCTION_RUNBOOK.md` | Added in Phase 12 | Deployment, required prod env, migration/upgrade (V3-era), observability, backup/restore, release/rollback; V4 live upgrade rehearsal still pending. |
| `docs/API_COMPATIBILITY.md` | Targeted updates (Phase 12) | Updated test counts/schema guidance/env limitations then; REST/SOAP scope remains a subset. |
| `docs/PHASE3_PLAN.md` | Marked historical at top | Retained as a 2026-11-21 proposal/baseline; superseded by current docs. |
| `docs/api-compatibility-analysis.md` | Historical pre-implementation analysis | Retained as background only. |
| `docs/ai/*.md`, `BUGTRACKER_AI_SKILL.md` | Updated for Phase 13 Step 5 evidence | `API.md`, `FEATURES.md`, `ARCHITECTURE.md`, `DATABASE.md`, `TESTING.md`, `STATUS.md`, and master skill reflect organization APIs, SOAP selection, and 184/184 H2 evidence. PostgreSQL Step 2 and Phase 12 evidence remain historical. |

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
| 17 | Phase 13 tenant enforcement/UI incomplete | Steps 3–5 validate central identity, selected project/issue/remaining-module paths, organization APIs and client selection; module-specific tenant tests are incomplete | Continue with remaining cross-module tenant checks and organization UI; do not claim full SaaS isolation. |
| 18 | V4 not yet applied to real/prod DB; PG16/CI pending | Verified only in disposable PostgreSQL 18.4 IT DBs; legacy fixture warning from `AuditBackfillRunner` on null `view_state` | Rehearse V4 on a restored copy of the real `mantis` database and run CI on PostgreSQL 16 before deployment; review non-failing warning. |
| 19 | Importer compatibility with V4 org columns unverified | Importer tests still blocked by missing Python deps; code not changed for NOT NULL `organization_id` | Validate/update `tools/import_mantis.py` and tests against the V4 schema before using the importer on V4 databases. |

### Open Questions for Maintainers

1. Which deployment target is authoritative for release gates: GitHub Actions Docker Compose smoke on PostgreSQL 16, or a specific managed PostgreSQL version?
2. Should Firefox/WebKit Playwright projects be required in CI, or is Chromium the supported automation target?
3. Should MySQL-source importer tests be added to CI via a MySQL service container?
4. Are refresh-token/revocation, shared rate-limit/throttle storage, and Prometheus/OTel metrics required for the next release?
5. Should broader browser E2E coverage (issues/Agile/dashboards/import-export/time report) be the next phase priority?
6. Is `AUTOMATION` an active product requirement or only a pricing placeholder?

## 5. Inspected/Changed Areas (Phase 13 Steps 2–3 Evidence Basis)

- **Schema/domain:** new `Organization`, `OrganizationMember`, `OrganizationRole`, `OrganizationRepository`, `OrganizationMemberRepository`, `OrganizationService`, `V4__phase13_organizations.sql`; `User.platformAdmin`; organization associations/ids on `Project`, `Tag`, `CustomField`, `News`, `SavedFilter`, `ApiToken`, `AgileIssueEvent`; org-scoped repository finders/name checks.
- **Creation paths/seeding:** `DataSeeder` (default org, admin platform flag, OWNER membership, sample project org), `ProjectController`, `TagController`, `CustomFieldController`, `NewsController`, `SavedFilterController`, `ApiTokenService`, `IssueService` (tag sync org lookup/creation), `AgileEventService` (organization id on events and move target org).
- **Tests:** new `OrganizationDomainIntegrationTest` (3 H2 tests); extended `PostgresIntegrationIT` (8) and `PostgresUpgradeIT` (2); existing integration fixtures updated (`ApiCompatibilityIntegrationTest`, `AgileHierarchyIntegrationTest`, `IssueFormIntegrationTest`, `KanbanEntitlementIntegrationTest`, `ProjectFeaturesIntegrationTest`, `ProjectMethodologyIntegrationTest`, `SavedFilterIntegrationTest`, `SprintEntitlementIntegrationTest`) to set default org where they construct project/root entities directly.
- **Step 3 security:** `AuthenticatedIdentity` and `TenantContext`; JWT organization claim validation/switch endpoint; org-scoped API token validation and management; tenant-aware `AccessService`; scoped web/REST project, issue, tag, custom-field, saved-filter, news and user paths; SOAP constrained to the single-active-membership compatibility path.
- **Step 3 tests:** `OrganizationAuthenticationIntegrationTest` (10) covers switching, revocation, expired/forged context, disabled users, project/issue isolation, API-token scope, platform-admin isolation and cross-org inheritance. Test fixtures now explicitly give test users organization memberships rather than weakening runtime authorization.
- **Verification:** current full H2 suite 179/179 across 26 classes; focused tenant suite 11/11; no PostgreSQL Step 3 run. Earlier Step 2 PostgreSQL 18.4 ITs remain historical evidence.
- **Docs updated:** `BUGTRACKER_AI_SKILL.md`, `docs/ai/API.md`, `FEATURES.md`, `ARCHITECTURE.md`, `STATUS.md`, `TESTING.md`; `DATABASE.md` remains the Step 2 schema record.
- **Phase 12 historical evidence basis:** backend config/security/test files, V3 baseline, live prod-profile startup/restart, cloned-DB upgrade, backup/restore, frontend tests/build, Playwright Chromium suite, CI/release workflows, Docker/compose/nginx files, backup/restore scripts, importer tooling.
- **Preserved user work:** pre-existing untracked `frontend/package-lock.json.backup` and `frontend/package.json.backup` were not modified or deleted. V1–V3 migrations unchanged (checksums verified).

**Uncommitted-state confirmation:** Phase 13 Step 2 and Step 3 changes are left uncommitted for user review; no commit was created. Pre-existing untracked frontend backup files remain untouched.
