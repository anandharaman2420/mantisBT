# BUGTRACKER_AI_SKILL.md

**Repository:** `D:\Anand\bugTracker\mantisBT-phase2-repo\repo`  
**Audience:** Future AI coding agents and developers working in this repository.  
**Documentation snapshot date:** 2026-12-25 (Phase 13 Step 5 implementation; H2 verified, broader tenant coverage partial)
**Inspected revision:** branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a115ec34c170e4e7f63d8b65b0b8ee4ec7d` (`feat(phase-12): complete production readiness and reliability`), tracking `origin/feature/phase-11-project-controls`. Phase 13 Steps 2–5 changes are in the **uncommitted working tree**; Step 5 is implemented with partial verification and Phase 13 is not complete.

> **Purpose of this file:** a single, evidence-based entry point for understanding the whole application before changing it. Read this file first, then the linked deep-dive documents under [`docs/ai/`](docs/ai/).
>
> **Phase 13 update:** Step 2 added additive Flyway V4 plus organization/membership entities, explicit `platform_admin`, per-organization ownership of tenant roots, default-organization backfill and per-organization name uniqueness (H2 + disposable PostgreSQL 18.4 verified). Step 3 adds validated request identity, JWT organization switching/revalidation, organization-scoped API tokens and tenant-aware project/issue access. Step 4 adds service-side checks in selected Agile, dashboard, import/export, project bulk, bulk category and notification paths. Step 5 adds organization/member APIs, platform organization metadata administration, JWT-only REST selection via the existing switch endpoint, and membership-validated SOAP `X-Organization-Id`. Focused management tests passed 4/4 and clean H2 suite passed 184/184 across 27 classes. Full module-specific tenant test coverage remains incomplete. This is **not full SaaS tenant isolation**: organization UI remains. PostgreSQL was not rerun for Steps 3–5. All changes remain **uncommitted**. Pre-existing untracked frontend backup files were preserved.

---

## 1. The Rules Every AI Agent Must Follow First

1. **Verify against source, tests, and executed evidence — not stale prose.** `docs/PHASE3_PLAN.md` is retained as a historical proposal (marked at top); `docs/api-compatibility-analysis.md` is a historical pre-implementation analysis; some historical claims in `tools/IMPORT.md` were not rerun. Current source/config/migrations/tests and [`docs/ai/TESTING.md`](docs/ai/TESTING.md) are authoritative.
2. **Never claim a test/check passed unless it was actually executed or current evidence is recorded.** Phase 13 evidence (2026-12-25):
   - Step 5 focused test: `mvn -B -ntp -f backend/pom.xml -Dtest=OrganizationManagementIntegrationTest test` exited **0**, 4/4. Clean full H2 regression: `mvn -B -ntp -f backend/pom.xml clean test` exited **0**, **27 test classes, 184 tests, 0 failures, 0 errors, 0 skipped**. The full suite includes organization/member/platform management, REST tenant context compatibility and SOAP selection tests. PostgreSQL, frontend and Playwright checks were not run for Step 5.
   - Backend unit/Spring-context suite: `mvn -B -ntp -f backend/pom.xml test` exited **0**; **26 test classes, 179 tests, 0 failures, 0 errors, 0 skipped** on H2 in-memory PostgreSQL mode (`application-test.yml`, Flyway disabled, `ddl-auto=create-drop`), including 3 organization-domain tests and 11 tenant authentication/security tests.
   - Focused tenant suite: `mvn -B -ntp -f backend/pom.xml -Dtest=OrganizationAuthenticationIntegrationTest test` exited **0**, 11/11; covers switching, forged/expired/revoked context, token scope, platform-admin separation, OWNER/ADMIN authority boundaries and selected tenant isolation. Step 3 PostgreSQL tests were **not run**.
   - Backend real PostgreSQL suite: `mvn -B -ntp -f backend/pom.xml -Ppostgres-it ... verify` passed **10 Failsafe PostgreSQL ITs** against local **PostgreSQL 18.4** (disposable databases): `PostgresIntegrationIT` **8/8** (fresh Flyway V1–V4 + Hibernate `ddl-auto=validate`, 34 `mantis_%` tables, V4 constraints/indexes/role check/last-owner guard/default org/admin OWNER/platform_admin, per-org uniqueness, JPA persistence) and `PostgresUpgradeIT` **2/2** (legacy fixture + V4 backfill/preserve data/idempotence). Also 3/3 `OrganizationDomainIntegrationTest` passed in that run.
   - Phase 12 evidence (2026-12-24, retained as historical): live production-profile startup, cloned pre-Phase-12 `mantis` DB upgrade (V3, 32 app tables) and backup/restore were executed on PostgreSQL 18.4; V4 was **not** applied to the real `mantis` database or verified by live prod startup. Frontend `npm test` (78) / `npm run build` and Playwright Chromium (40 passed, 5 skipped) were not rerun for Step 3.
   - **Not verified locally:** Docker builds/compose runtime/nginx container proxy (Docker not installed); GitHub Actions workflow execution; importer Python tests (`pgserver`/`psycopg2`/`pymysql` not installed locally) and MySQL importer tests (no `mysqld`); final Playwright Firefox/WebKit rerun (only Chromium was rerun after the last Phase 12 fix); PostgreSQL 16/JDK 17/Node 20 exact runtimes (local was PostgreSQL 18.4/Java 21/Node 22; CI configures PG16/JDK17/Node20). Do not describe these as verified.
3. **Distinguish H2 from PostgreSQL.** Backend unit/Spring-context tests use H2 (`MODE=PostgreSQL`), `ddl-auto=create-drop`, Flyway off. Development runtime (`application.yml`) uses Flyway V1–V4 plus `ddl-auto=update`; production (`application-prod.yml`) forces Flyway enabled + `ddl-auto=validate` + `sample-data=false` and requires explicit secrets. Only the `postgres-it` Maven profile/Failsafe ITs and live checks exercised real PostgreSQL.
4. **Preserve authorization and visibility invariants.** Project access is membership-based; public visibility flags do not grant project access. Private issues return 404 to users who cannot see them. Do not bypass `AccessService`, `IssueService`, or entitlement checks. Step 3 stores validated tenant identity in the request's Spring Security principal; organization claims and API-token scopes are revalidated against active membership. OWNER/ADMIN access stays within the active organization; MEMBER uses project roles; platform administration does not imply project access. `OrganizationService.organizationForUser` is a legacy data-assignment fallback, never an authorization decision. Full tenant scoping is not complete.
5. **Reuse existing services.** Controllers, REST/SOAP translators, bulk actions, imports, and dashboards must go through existing service-layer permission/workflow/history logic; do not duplicate business rules.
6. **Do not perform unrequested refactors, schema changes, business-rule changes, dependency upgrades, or renames.** Preserve issue status IDs, Agile calculations/sprints/Scrum/Kanban behavior, and project permissions.
7. **Preserve existing user work.** Check `git status` before editing; keep pre-existing untracked files untouched. Do not revert unrelated tracked changes. Do not commit unless explicitly asked.
8. **Keep schema/entity/migration/docs synchronized.** If a future task changes a table/column, update the JPA entity and add a new Flyway migration (never edit applied V1/V2/V3/V4); keep V4 additive/guarded and verify with `-Ppostgres-it`. V1–V3 checksums have not changed (`V1` `6E0570F7…527B`, `V2` `4E455996…502B`, `V3` `EF4908D0…20A`).
9. **Update this documentation when behavior changes.** At minimum update the affected file in `docs/ai/` and any affected status label/evidence in features/status/testing docs. Do not leave stale prose contradicting code.
10. **Use the required status vocabulary only with evidence.** See §7.

---

## 2. What This Application Is

A Java/Spring Boot + Angular + PostgreSQL port/reimplementation of MantisBT core issue tracking, grown through Phases 1–12.

| Layer | Verified technology |
|---|---|
| Backend | Java 17 target (`pom.xml`); Spring Boot 3.3.5; Maven; Spring Web, Spring Data JPA (Hibernate), Spring Security, Validation, Mail, Actuator; springdoc-openapi 2.6.0 (`springdoc-openapi-starter-webmvc-ui`); JJWT 0.12.6; PostgreSQL JDBC; Flyway core + `flyway-database-postgresql`; Apache POI 5.2.5; Lombok; JUnit + H2 for unit tests |
| Frontend | Angular `^18.2.0` standalone components and lazy routes; TypeScript `~5.5.4`; RxJS `~7.8`; ECharts `^5.6.0`; Playwright `^1.66.0` dev dependency; scripts `test:e2e`, `test:e2e:chromium` |
| Database | PostgreSQL 16 in `docker-compose.yml` and CI; runtime default dev URL `jdbc:postgresql://localhost:5432/mantis` with dev defaults `postgres`/`root` in `application.yml`; production profile has **no defaults** and requires `DB_URL/DB_USER/DB_PASSWORD/JWT_SECRET/ADMIN_PASSWORD/CORS_ORIGINS/APP_BASE_URL` |
| Dev topology | Backend `:8080`; Angular dev server `:4200` with `frontend/proxy.conf.json` forwarding `/api` to `http://localhost:8080` |
| Docker topology | `postgres:16` + backend (JRE 17, non-root `spring` user, Actuator healthcheck) + frontend nginx (`:80` → host `8081`, proxies `/api/` to `backend:8080`, forwards `X-Correlation-Id`) |
| API compatibility | Web JSON API under `/api/**`; Mantis-compatible REST under `/api/rest/**` (snake_case DTOs); MantisConnect-style SOAP at `/api/soap` + WSDL `/api/soap/mantisconnect.wsdl`; long-lived API tokens via `/api/tokens` |
| API docs/observability | OpenAPI at `/v3/api-docs`, Swagger UI under `/swagger-ui/**`; Actuator `/actuator/health` (+ liveness/readiness probes), `/actuator/info` public, `/actuator/metrics` authenticated; `X-Correlation-Id` on every response + MDC logging |

**Repository layout (top level):**
- `backend/` — Spring Boot app, Flyway migrations (`db/migration/V1,V2,V3,V4` + `beforeMigrate.sql`), H2 tests, `postgres-it` Failsafe ITs, `Dockerfile`, `.dockerignore`
- `frontend/` — Angular app, Node logic tests, Playwright specs/config (`webServer` + scripts), `Dockerfile`, `nginx.conf`, `.dockerignore`
- `docs/` — `PRODUCTION_RUNBOOK.md`, generated/updated docs under `docs/ai/`, historical docs, Postman collection, bulk templates
- `tools/` — MantisBT data importer (`import_mantis.py`), `IMPORT.md`, Python tests
- `.github/workflows/ci.yml` and `release.yml` — CI and release workflows (not executed on GitHub during Phase 12)
- `docker-compose.yml`, `.env.example` — full-stack deployment and configuration example
- `scripts/backup-postgres.sh`, `scripts/restore-postgres.sh` — verified backup/restore scripts (custom-format `pg_dump`, SHA-256 checksum, `--yes` guard, `pg_restore --clean --if-exists --single-transaction`)
- `.agents/`, `.github/modernize/` — tooling/harness metadata, not application runtime

---

## 3. First Commands (Use Carefully)

### Run locally (development)
```powershell
# 1) Database: compose reads .env (POSTGRES_DB/USER/PASSWORD defaults mantis; POSTGRES_PASSWORD required)
docker compose up -d postgres

# 2) Backend — either pass matching DB settings or rely on local dev defaults:
cd backend
$env:DB_URL="jdbc:postgresql://localhost:5432/mantis"
$env:DB_USER="mantis"; $env:DB_PASSWORD="<POSTGRES_PASSWORD>"
mvn spring-boot:run

# 3) Frontend (Angular dev server on :4200, proxies /api to :8080)
cd frontend
npm ci        # or npm install
npm start
```
Development defaults (`application.yml`): DB `jdbc:postgresql://localhost:5432/mantis`, user `postgres`, password `root`; admin seeded only when the user table is empty (`administrator`/`root`); `Sample Project` seeded only when `SEED_SAMPLE_DATA=true` (default true) and project table is empty. Change dev defaults before any shared use.

### Production (Docker Compose, runtime unverified locally)
```bash
cp .env.example .env    # then replace POSTGRES_PASSWORD, JWT_SECRET, ADMIN_PASSWORD, CORS_ORIGINS, APP_BASE_URL
docker compose up -d --build
```
Startup refuses weak/default/placeholder secrets, requires minimum lengths (JWT >= 32, DB/admin passwords >= 12), rejects wildcard/empty CORS, forces `ddl-auto=validate`, disables sample data. Administrator is seeded only when the user table is empty; restarts never reset its password. Full details and backup/upgrade/release steps: [`docs/PRODUCTION_RUNBOOK.md`](docs/PRODUCTION_RUNBOOK.md).

### Tests / build (Phase 13 Step 5 and prior PostgreSQL/Phase 12 evidence)
```powershell
cd backend
mvn -B -ntp -f backend/pom.xml clean test # Step 5: 184 tests / 27 classes on H2
mvn -B -ntp -f backend/pom.xml -Dtest=OrganizationAuthenticationIntegrationTest test # 11 focused tests

# Real PostgreSQL ITs (disposable databases + env; see TESTING.md)
$env:PG_IT_URL='jdbc:postgresql://localhost:5432/mantis_pg_it'
$env:PG_IT_UPGRADE_URL='jdbc:postgresql://localhost:5432/mantis_pg_upgrade_it'
$env:PG_IT_USER='postgres'; $env:PG_IT_PASSWORD='<password>'
mvn -B -ntp -f backend/pom.xml -Ppostgres-it '-Dtest=OrganizationDomainIntegrationTest' '-Dit.test=PostgresIntegrationIT,PostgresUpgradeIT' verify
# 3 domain tests + 8 fresh-PG + 2 upgrade-PG ITs passed (PG 18.4)
mvn -q -DskipTests package           # target/mantis-backend-1.0.0.jar

cd frontend
npm test                             # 78 Node logic tests (Phase 12 run; not rerun for Step 3)
npm run build                        # Angular production build (Phase 12 run)
npx playwright test --project=chromium   # Phase 12 run: 40 passed, 5 skipped; not rerun for Step 3
```
Not run locally in this review:
- Full V4 upgrade against the real local `mantis` database or live prod-profile startup on V4 (only disposable PostgreSQL IT databases were migrated/validated).
- `tools/tests/test_importer.py` / `test_importer_mysql.py` — Python importer tests (need `pgserver`, `psycopg2`, `pymysql`, and local `mysqld` for MySQL; see `tools/IMPORT.md`; CI runs the PostgreSQL-source test).
- Docker builds/compose/nginx runtime; GitHub Actions workflows; final Firefox/WebKit Playwright run; PostgreSQL 16/JDK 17/Node 20 exact runtimes (Phase 12 local checks used PostgreSQL 18.4/Java 21/Node 22).

### Important startup/environment facts
- `application.yml` defaults: `JPA_DDL_AUTO:update`, Flyway enabled (`baseline-on-migrate=true`, `baseline-version=0`), `SEED_SAMPLE_DATA:true`, mail health disabled (`MAIL_HEALTH_ENABLED:false`). Logging pattern includes correlation id `[corr=...]`.
- `application-prod.yml`: no default secrets; overrides datasource/JWT/admin/base-url/CORS to required env vars, `ddl-auto=validate`, `flyway.validate-on-migrate=true`, sample data false, Actuator exposure `health,info,metrics` (health details never shown; probes enabled), server error details hidden.
- `StartupSecurityValidator` (runs only when `prod` profile active): fails fast on weak/default/placeholder JWT/admin/DB secrets, too-short secrets, and empty/wildcard CORS. `ADMIN_PASSWORD` is only needed/validated for production startup (and only used to seed an empty user table).
- `CorrelationIdFilter`: echoes safe incoming `X-Correlation-Id` (<=64 chars `[A-Za-z0-9._-]`) or generates a UUID, stored in MDC; never logs bodies/tokens/attachments. nginx passes `$request_id`.
- `SecurityConfig`: public `/actuator/health/**`, `/actuator/info`, `/v3/api-docs/**`, `/swagger-ui/**`; other actuator endpoints (including metrics) authenticated; exposes `X-Correlation-Id` via CORS.
- `ApiExceptionHandler`: unexpected API errors log server-side and return generic `500`; preserves Spring `ErrorResponse` 4xx semantics; oversized multipart returns `413`.
- Frontend build output: `frontend/dist/mantis-frontend/browser`; Docker image serves it via nginx (`frontend/nginx.conf`).

---

## 4. Architecture at a Glance

```mermaid
flowchart LR
  subgraph Browser["Angular 18 SPA (frontend/)"]
    UI["Pages/Agile/Shared components<br/>signals + RxJS"]
    AUTH["AuthService<br/>localStorage token/project"]
    API["ApiService<br/>/api/** HTTP"]
    UI --> AUTH --> API
  end

  subgraph Edge["Dev proxy / nginx"]
    PROXY["proxy.conf.json :4200<br/>or nginx /api/ -> backend:8080<br/>+ X-Correlation-Id"]
  end

  subgraph Backend["Spring Boot 3.3.5 (backend/)"]
    CORR["CorrelationIdFilter<br/>MDC + X-Correlation-Id"]
    SEC["Spring Security + JwtAuthFilter<br/>JWT or API token"]
    FILT["ApiRequestFilter<br/>rate limit/logging for /api/rest,/api/soap"]
    WEB["@RestController web/api/soap<br/>DTO validation"]
    SVC["Service layer<br/>IssueService, AccessService,<br/>EntitlementService, etc."]
    REPO["Spring Data JPA repositories<br/>(33 interfaces)"]
    MAIL["NotificationService +<br/>MailDispatcher async after commit"]
    OBS["Actuator health/info/metrics<br/>OpenAPI /v3/api-docs"]
    CORR --> SEC --> FILT --> WEB --> SVC --> REPO
    SVC --> MAIL
  end

  subgraph DB["PostgreSQL 16"]
    PG[("34 application tables + join tables<br/>Flyway V1/V2/V3/V4 + beforeMigrate<br/>dev: Hibernate update; prod: validate")]
  end

  API --> PROXY --> CORR
  REPO --> PG
```

**Backend package map (`backend/src/main/java/com/mantis/`):**
- `domain/` — 33 JPA entities/tables plus enum/constant helpers (`Lookups`, `Edition`, `Feature`, `StatusCategory`, `SprintStatus`, `AgileEventType`, `OrganizationRole`)
- `repo/` — 33 Spring Data JPA repository interfaces
- `service/` — business logic: `AccessService`, `IssueService`, `IssueExtrasService`, `BulkService`, `ProjectBulkService`, `CustomFieldService`, `CustomFieldRuleService`, `FilterService`, `HistoryService`, `IssueAuditService`, `AgileService`, `BacklogService`, `SprintService`, `BoardService`, `BoardConfigService`, `AgileEventService`, `AgileTimelineService`, `AgileReportService`, `ProjectConfigService`, `BugAgingService`, `DashboardService`, `ExcelImportExportService`, `ExcelWorkbookService`, `ExportService`, `NotificationService`, `MailDispatcher`, `ApiTokenService`, `EntitlementService`, `SummaryService`, `MyViewService`, `ReleaseNotesService`, `StatusCategoryService`, `OrganizationService`, plus DTO mapper/helpers
- `web/` — web REST controllers under `/api` (issues, projects, users, auth, config, meta, tags, news, custom fields/rules, saved filters, reports, overview, time tracking, sprints/backlog/boards, agile, agile reports, dashboards, import/export, project config, audit, tokens)
- `api/rest/` — Mantis-compatible REST controllers + DTOs/mapper/error handler
- `api/soap/` — SOAP controller, auth, mapper, XML/fault helpers
- `security/` — `JwtService`, `JwtAuthFilter`, `CurrentUser`, `LoginThrottle`, `LoginAttemptService`, `PasswordService` (in service), `ClientIp`
- `config/` — `SecurityConfig`, `DataSeeder`, `ApiProperties`, `ReportProperties`, `ApiRequestFilter`, `ApiExceptionHandler`, `StartupSecurityValidator`, `CorrelationIdFilter`, `OpenApiConfig`, `MantisApplication`

**Key request flow:** Angular HTTP interceptor adds bearer token → `CorrelationIdFilter` sets/echoes correlation id → `JwtAuthFilter` resolves enabled user from JWT or API token → controller → transactional service (checks `AccessService` + entitlement/methodology + workflow) → repositories; changes write `IssueHistory`, Agile event ledger, audit columns, and queue notifications for async send after commit.

See [ARCHITECTURE.md](docs/ai/ARCHITECTURE.md), [FRONTEND.md](docs/ai/FRONTEND.md), [DATABASE.md](docs/ai/DATABASE.md), and [API.md](docs/ai/API.md).

---

## 5. Core Domain Invariants (Do Not Break)

- **Access levels (Mantis numeric values):** `ANYBODY=0`, `VIEWER=10`, `REPORTER=25`, `UPDATER=40`, `DEVELOPER=55`, `MANAGER=70`, `ADMINISTRATOR=90`.
- **Project access:** administrators see/access all projects globally. Other users need an explicit `mantis_project_user_list_table` membership row, or inherit the role from a parent via a sub-project with `inheritParent=true` when the user can see the parent. Public project/issue visibility flags do **not** substitute for membership.
- **Project hierarchy:** one parent per project; cycles rejected; deleting a project with children rejected. Selecting a project includes visible sub-projects. Categories/versions/custom fields may be inherited from ancestors when configured.
- **Issues:** `Issue` merges Mantis bug + bug text tables; `Note` merges note + note text. `issue_type` values: bug=10, task=20, user story=30, epic=40, subtask=50. Legacy rows default to bug. Status IDs 10–90, resolution IDs 10–90, priority/severity numeric values must not change.
- **Private issues (`view_state=50`):** visible only to reporter, handler, or a user with developer+ role in that project. Invisible issues return **404** (not 403) to prevent probing.
- **Private notes:** hidden unless author/appropriately privileged; private issues/notes are excluded from reports, notifications, dashboards, and exports for users who cannot see them.
- **Workflow/edit rules:** creating an issue requires reporter role; normal update requires updater role; resolved/closed issues are read-only for normal edits except managers; status changes require developer in the project; reopening and resolution follow `IssueService.changeStatus`; all changes are logged to history.
- **Delete:** requires developer+; deletes dependent rows (notes, attachments, history, monitors, relationships, custom field values, sprint links) and records an Agile delete snapshot; detaches children/epic links. There is no soft delete of issues.
- **Move:** requires developer in source project and reporter in target; preserves issue ID/history; category matched by name; handler dropped if not developer in target; custom field values for fields not used by target dropped.
- **Copy:** requires reporter in target project; creates new issue (status new, reporter = caller, unassigned), copies tags/custom fields, optionally notes/attachments, optionally links to original.
- **Bulk operations:** max 200 issue IDs per request; each issue in its own transaction through normal single-issue service methods; partial success reported with failures.
- **Editions/methodologies:** `app.subscription.edition` defaults to `PREMIUM`. `BASIC` = issue tracking + basic methodology (10); `ADVANCED` = + Scrum (20) + SCRUM_BACKLOG; `PREMIUM` = + Kanban (30), ADVANCED_REPORTS, WORKFLOW_CUSTOMIZATION, AUTOMATION (entitlement flag; no generic automation engine found). New projects default to BASIC; methodology changes require manager/admin and edition allowance, with an existing-methodology exception when edition no longer offers it (see tests).
- **Agile hierarchy:** epic cannot have a parent; story/task/bug/subtask parent type constraints; parent and child must be in same project; subtask requires a parent; no cycles/self-parent. Story points/acceptance criteria editable subject to role; issue-type custom field rules apply.
- **Sprints:** project must be Scrum methodology + entitlement; lifecycle `FUTURE → ACTIVE → COMPLETED`; only one active sprint per project; completed sprint historical state is preserved via append-only Agile event ledger; backlog ordering handled separately.
- **Dashboards/configs/filters:** private by default; dashboard sharing/defaults/templates and project-scoped config sections are validated; all issue queries run through the visibility specification (`FilterService`/`IssueService`). Public saved-filter sharing must be enabled by project config (`filter.allowPublicSharing`).
- **History/audit:** every single-issue edit records history; Phase 10 Agile event ledger is append-only and unique by `(source, source_id)` to prevent duplicates; Phase 11 audit timestamp/user columns are populated from real events and backfilled only from existing history via idempotent `AuditBackfillRunner`.
- **Organization foundation (Phase 13 Step 2):** `Organization` (slug unique) and `OrganizationMember` (`role` OWNER/ADMIN/MEMBER scoped per organization, unique `(organization_id, user_id)`, active flag) are separate from project roles and global `User.platformAdmin`; legacy `access_level >= 90` never implies platform admin. Tenant root rows (`Project`, `Tag`, `CustomField`, `News`, `SavedFilter`, `ApiToken`) require an organization FK; `AgileIssueEvent.organization_id` is a plain indexed snapshot id (no FK) to preserve append-only evidence. Project/Tag/CustomField names are unique per `(organization_id, name)`, not globally. V4 backfills the deterministic `default` org, default-org memberships (`access_level >= 90` → OWNER, else MEMBER), org ownership, and marks only built-in `administrator` as platform admin when no platform admin exists. Multiple active OWNERs are allowed, but a PostgreSQL trigger blocks removing/deactivating/moving/demoting the last active OWNER. `OrganizationService.organizationForUser` remains a compatibility data-assignment fallback; it is not used as request tenant authorization or context.
- **Schema/data safety:** Flyway `V1`/`V2`/`V3` checksums and history rows must remain intact; `V4` is additive only (guarded tables/columns/constraints/indexes/trigger) and never edits applied migrations. V4 drops legacy single-column global `name` unique constraints/indexes on project/tag/custom-field while backfilling before enforcing NOT NULL; never drop tables/columns or fabricate historical data during migrations/upgrades. V4 was verified on disposable PostgreSQL 18.4 databases only — not yet applied to the real `mantis` database.

---

## 6. Feature, API, and Route Summaries

- **Production runbook:** [PRODUCTION_RUNBOOK.md](docs/PRODUCTION_RUNBOOK.md) — required prod env, deployment, migrations/upgrade, observability, backup/restore, release/rollback.
- **Feature inventory with evidence/status:** [FEATURES.md](docs/ai/FEATURES.md)
- **Web REST, Mantis REST/SOAP, tokens, endpoint tables, config switches:** [API.md](docs/ai/API.md)
- **Frontend routes, components, services, guards, Playwright, logic tests:** [FRONTEND.md](docs/ai/FRONTEND.md)
- **Schema, tables, ERD, Flyway V1–V4, migrations, seed/import:** [DATABASE.md](docs/ai/DATABASE.md)
- **Testing evidence, exact counts/commands, verified vs not verified:** [TESTING.md](docs/ai/TESTING.md)
- **Overall status, doc state, gaps, unresolved questions, inspected areas:** [STATUS.md](docs/ai/STATUS.md)

### Frontend route map (verified in `frontend/src/app/app.routes.ts`)
Public: `/login`. Authenticated shell (`''` → dashboard): `/summary`, `/my-view`, `/roadmap`, `/changelog`, `/issues`, `/report`, `/issues/:id`, `/issues/:id/edit`, `/agile` + `/agile/epics|stories|tasks|subtasks|hierarchy[/:id]|backlog|sprints[/:id]|scrum-board|kanban-board|reports` (guarded by agile/scrum/kanban guards), `/projects`, `/dashboards`, `/import-export`, `/bug-aging`, `/project-config`, `/board-config`, `/custom-field-rules`, `/users`, `/custom-fields`, `/time-report`, `/account`. Wildcard redirects to `''`.

### Backend service groups
Auth/users/tokens · Projects/categories/versions/members · Issues/workflow/bulk/move/copy · Notes/attachments/monitors/relationships/tags/history · Custom fields + per-issue-type rules · Saved filters/advanced query · Time tracking · Overview/My View/Roadmap/Changelog/Summary · Agile hierarchy · Scrum backlog/sprints · Scrum/Kanban boards + WIP · Agile reporting timeline · Editions/methodology · Project configuration/board config · Bug aging · Audit columns/backfill · Custom dashboards/widgets/shares/templates · Excel import/export + jobs · Notifications/email · Config/meta/news · REST/SOAP compatibility + API tokens · Actuator/OpenAPI/correlation id.

---

## 7. Status Vocabulary and High-Level Snapshot

Use only these labels, assigned based on evidence:

| Label | Meaning |
|---|---|
| `IMPLEMENTED` | Code exists and was inspected; no executed test directly covering it in this review, or not enough evidence for the stronger label. |
| `IMPLEMENTED_AND_TESTED` | Code exists and passed reviewed automated tests/live checks executed in this environment (state layer/caveat, e.g., H2/Node logic/PostgreSQL 18.4). |
| `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` | Code exists and may have partial tests, but end-to-end/real-environment/UI/CI coverage is missing or not run. |
| `PARTIALLY_IMPLEMENTED` | Only a subset of the target behavior exists (e.g., subset of MantisConnect/SOAP operations). |
| `NOT_IMPLEMENTED` | Absent or not found in source/config/docs. |
| `NEEDS_INVESTIGATION` | Conflicting docs, requires runtime verification, or source evidence is insufficient. |

Final-report mapping: `IMPLEMENTED_AND_TESTED` → **tested-verified** (with environment caveat); `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED`/`IMPLEMENTED` → **implemented-not-fully-verified**; `PARTIALLY_IMPLEMENTED`/`NOT_IMPLEMENTED` → **not implemented (full scope)**; environment blockers → **blocked locally**.

**Phase 13 Step 5 snapshot (details/evidence in [TESTING.md](docs/ai/TESTING.md) and [STATUS.md](docs/ai/STATUS.md)); Phase 12 snapshot retained below:**
- **Implemented, partially verified (Step 5):** Step 4 service ownership validation remains in selected Agile, dashboard, Excel import/export, bulk project setup/category/member, and notification paths. Step 5 adds organization/member APIs, OWNER/ADMIN hierarchy and last-owner protection, platform organization metadata endpoints, REST organization selection through JWT switching, and SOAP `X-Organization-Id` validation. Focused management suite passed 4/4; clean H2 regression passed 184/184 across 27 classes. No PostgreSQL, frontend or Playwright run for Step 5. Broad per-module isolation tests remain incomplete; do not claim complete tenant isolation.
- **Step 3 foundation:** central authenticated tenant identity; JWT organization claim validation and switch endpoint; organization-scoped API tokens; tenant-aware AccessService and selected project/issue paths; previously verified with 11 focused tests and full H2 suite 179/179. Step 2 PostgreSQL fresh/upgrade evidence remains historical.
- **Implemented + tested (Step 3 executed evidence, 2026-12-25):** central authenticated tenant identity; JWT organization claim validation and switch endpoint; organization-scoped API tokens; tenant-aware AccessService and selected project/issue paths; 11 focused tenant tests and full H2 suite 179/179 across 26 classes. Step 2 PostgreSQL 18.4 fresh/upgrade evidence remains historical; PostgreSQL was not rerun for Step 3. **Not complete:** full tenant isolation across remaining modules, organization management UI/APIs, REST/SOAP multi-org switching, and live/prod V4 migration.

**Phase 12 snapshot (historical; details/evidence in [TESTING.md](docs/ai/TESTING.md) and [STATUS.md](docs/ai/STATUS.md)):**
- **Implemented + tested (executed evidence at Phase 12):** Phase 1–11 backend features; Phase 12 production profile fail-fast startup validation; complete additive Flyway V3 baseline tested fresh and upgrade on real PostgreSQL 18.4; cloned pre-Phase-12 DB upgrade preserving data; Actuator health/info/metrics auth boundary + OpenAPI + correlation header; backup/restore; frontend 78 logic tests/build; Playwright Chromium 40 passed/5 skipped. These are historical Phase 12 checks, not rerun for Step 3.
- **Implemented but not fully verified locally:** full Docker Compose stack/Dockerfiles/nginx proxy runtime (Docker absent locally); GitHub Actions CI and release workflows (not executed on GitHub); importer Python tests (missing local deps; MySQL needs server); generic 500/413 live response assertions; SMTP delivery; broader UI E2E/accessibility; bulk/move/copy/time-tracking/notifications/API logging/CSV+SpreadsheetML exports lack dedicated tests.
- **Not implemented / partial:** full MantisBT parity (LDAP, plugin system, RSS, wiki, localization, full REST/SOAP, sponsorship), generic `AUTOMATION` engine beyond entitlement flag, JWT refresh/revocation, shared rate-limiter/throttle store, Prometheus registry/structured JSON logging, built-in backup scheduler, Angular TestBed component specs.
- **Constraints/caveats:** local PostgreSQL 18.4 vs compose/CI target 16; local Java 21 vs target 17; final Playwright run Chromium only (Firefox/WebKit not rerun after final fix); in-memory login throttle and API rate limit are per-instance.

---

## 8. Documentation Update Policy

When code changes in the future:
1. Update the relevant deep-dive doc(s) under `docs/ai/`:
   - endpoint/auth/error/config/observability change → `API.md`; architecture/filter/deployment/CI → `ARCHITECTURE.md`
   - entity/schema/migration/backup change → `DATABASE.md` and `docs/PRODUCTION_RUNBOOK.md`
   - feature/permission/workflow change → `FEATURES.md`
   - route/component/service/Playwright change → `FRONTEND.md`
   - test/command/CI change → `TESTING.md`
   - status/conflict/gap resolution → `STATUS.md` and master snapshot
2. Re-run the relevant test commands and record exact commands/results, environment (H2 vs real PostgreSQL/version, Node/Java version), and date.
3. Update status labels only to the strength the evidence supports.
4. Keep `BUGTRACKER_AI_SKILL.md` links and snapshot consistent with the deep-dive docs and `docs/PRODUCTION_RUNBOOK.md`.
5. Never silently overwrite user changes or unrelated docs; never commit unless asked.

---

## 9. Known Gaps / Unresolved Items (Summary)

Full details and open questions are in [STATUS.md](docs/ai/STATUS.md). The most important:
- **Phase 13 is not complete:** Steps 2–5 provide the organization schema, central tenant/security foundation, selected module checks, and organization/member/platform APIs plus client selection. Full tenant-scoped authorization across all modules and Angular organization UI remain unimplemented. Do not claim full SaaS tenant isolation.
- **V4 not yet applied outside disposable IT DBs:** only disposable local PostgreSQL 18.4 databases were migrated/validated; the real local `mantis` database and live prod-profile startup were not migrated with V4. PostgreSQL 16/CI upgrade execution remains pending. Local V4 upgrade fixture emitted a non-failing legacy `view_state` null warning from `AuditBackfillRunner`.
- **Docker runtime not executed locally:** Dockerfiles, compose full stack, nginx proxy and CI docker job exist but Docker CLI/engine was unavailable; treat as `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` until CI or a Docker host smoke passes.
- **CI/release workflows not executed:** `.github/workflows/ci.yml` (backend real-PG ITs, frontend tests/build, Playwright Chromium E2E, importer PG test, Docker build+compose smoke) and `.github/workflows/release.yml` (GHCR images + GitHub release) were written/updated but never run on GitHub. Branch pushes now trigger `main`, `phase-2`, `phase-*`, `feature/**`, plus all pull requests and manual dispatch.
- **Environment/version gaps:** verified locally on PostgreSQL 18.4 / Java 21 / Node 22; CI targets PostgreSQL 16 / JDK 17 / Node 20. PostgreSQL upgrade path beyond the tested fixtures (fresh, legacy Phase 11 fixture, cloned local Phase 11 DB) is not exhaustive.
- **Importer runtime:** Python importer tests were not run locally (`pgserver`/`psycopg2`/`pymysql` missing); MySQL-source test needs local `mysqld` and is not in CI. Historical scale claims in `tools/IMPORT.md` were not re-measured.
- **Playwright coverage:** final verified run Chromium only (40 passed, 5 intentional skips in `users.spec.ts`); Firefox/WebKit not rerun after the last fix; no Angular TestBed specs; most pages rely on logic tests + build only. Playwright uses Angular dev server via `webServer`; nginx production proxy not browser-tested locally.
- **Security/operations limitations:** login throttle and API rate limit are in-memory per instance; no JWT refresh/revocation; no Prometheus/OTel/JSON structured logging; backup scheduling/retention is external (scripts only); SMTP disabled by default and delivery unverified.
- **Mantis compatibility scope:** REST/SOAP is a tested subset, not full MantisBT 2.28.4 parity. Refer to supported operations in `API.md`/`docs/API_COMPATIBILITY.md`.
- **Outstanding doc nuance:** historical sections inside `docs/PHASE3_PLAN.md` and `docs/api-compatibility-analysis.md` describe earlier snapshots; they are marked historical at top and superseded by `docs/ai/` + `docs/PRODUCTION_RUNBOOK.md`.

---

## 10. Inspected Areas (Evidence Basis)

Reviewed across the documentation and Phase 13 Steps 2–5 implementation (starting HEAD `8a7a6a1` + working tree):
- Repository security/auth/access, organization/JWT/API-token and selected tenant-scoped controller/service paths; new organization/member/platform controllers and SOAP selection; `OrganizationManagementIntegrationTest` (4/4). Executed full H2 suite (184/184 across 27 classes). Step 2's PostgreSQL 18.4 ITs (10/10) are historical; no PostgreSQL Step 3–5 verification.
- Phase 12 evidence basis (historical): backend config/security/test files, V3 baseline, live prod-profile startup/restart, cloned-DB upgrade, backup/restore, frontend tests/build, Playwright Chromium suite, CI/release workflows, Docker/compose/nginx files, backup/restore scripts, importer tooling.

**Confirmation:** all Phase 13 Step 2–5 changes are left **uncommitted** for user review; no commit was created. Pre-existing untracked backup files `frontend/package-lock.json.backup` and `frontend/package.json.backup` remain untouched.
