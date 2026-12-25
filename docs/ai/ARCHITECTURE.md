# Architecture

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [DATABASE.md](DATABASE.md) · [API.md](API.md) · [FRONTEND.md](FRONTEND.md) · [FEATURES.md](FEATURES.md) · [TESTING.md](TESTING.md)

**Snapshot:** 2026-12-25, Phase 13 Step 5 implementation in the uncommitted worktree on branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a115ec34c170e4e7f63d8b65b0b8ee4ec7d`. Evidence: [`TESTING.md`](TESTING.md) · [`STATUS.md`](STATUS.md). Steps 4–5 add service ownership checks in selected modules and organization/member/platform APIs; complete SaaS tenant isolation is not established.

## 1. System Context

```mermaid
flowchart TB
  subgraph Clients
    SPA["Angular 18 SPA<br/>(browser, localStorage JWT/project)"]
    EXT["External Mantis-compatible clients<br/>(REST / SOAP / API tokens)"]
    IMP["tools/import_mantis.py<br/>(one-time live MantisBT data import)"]
  end

  subgraph Runtime["Application runtime"]
    EDGE["Dev: Angular proxy :4200 -> :8080<br/>Prod: nginx :80 /api/ -> backend:8080<br/>+ X-Correlation-Id"]
    API["Spring Boot backend :8080<br/>/api/**, /api/rest/**, /api/soap<br/>/actuator/health|info|metrics, /v3/api-docs"]
    CORR["CorrelationIdFilter<br/>X-Correlation-Id + MDC"]
  end

  PG[("PostgreSQL 16<br/>mantis database")]
  SMTP["SMTP server<br/>(optional; disabled by default)"]

  SPA --> EDGE --> CORR --> API
  EXT --> CORR
  IMP --> PG
  API --> PG
  API -. "async after commit" .-> SMTP
```

- Single Spring Boot deployable serves the web API and the Mantis-compatible REST/SOAP layers.
- Angular is a separate SPA build served by nginx in Docker (`frontend/Dockerfile`) or `ng serve` in development.
- PostgreSQL is the only production datastore; attachments are stored as `bytea` in `mantis_bug_file_table`.
- Email is sent asynchronously after commit when enabled; by default `MAIL_ENABLED=false`.
- The Python importer is standalone tooling; it is not part of the application runtime.

## 2. Backend Layering

```mermaid
flowchart LR
  REQ["HTTP request"] --> SEC["Spring Security filter chain<br/>CORS, stateless, headers"]
  SEC --> JWT["JwtAuthFilter<br/>JWT or API token"]
  JWT --> RL["ApiRequestFilter<br/>/api/rest + /api/soap only<br/>rate limit/logging"]
  RL --> CTRL["Controllers<br/>web/, api/rest/, api/soap/"]
  CTRL --> VAL["Jakarta Validation + DTOs<br/>Dtos.java / RestDtos.java"]
  VAL --> SVC["Transactional services<br/>service/"]
  SVC --> ACC["AccessService<br/>project access/visibility"]
  SVC --> ENT["EntitlementService<br/>edition/features/methodology"]
  SVC --> REPO["Spring Data JPA repositories<br/>repo/"]
  REPO --> DB[("PostgreSQL via Hibernate")]
```

**Package responsibilities (`backend/src/main/java/com/mantis/`):**

| Package | Responsibility |
|---|---|
| `MantisApplication` | `@SpringBootApplication`, async enabled (notifications). |
| `config` | `SecurityConfig`, CORS/headers, `DataSeeder` (default organization + admin/OWNER membership + optional sample project), `ApiProperties`, `ReportProperties`, `ApiRequestFilter`, `ApiExceptionHandler`, `StartupSecurityValidator`, `CorrelationIdFilter`, `OpenApiConfig`. |
| `domain` | 33 JPA entities mapped to Mantis-style `mantis_*_table` names (incl. `Organization`, `OrganizationMember`, `OrganizationRole`, explicit `User.platformAdmin`, and organization ownership on root entities) plus `Lookups`, `Edition`, `Feature`, `StatusCategory`, `SprintStatus`, `AgileEventType`. |
| `repo` | 33 Spring Data JPA repositories; custom org-scoped finders/count queries used by reports and services. |
| `service` | Core business rules: `IssueService` (create/update/status/delete/move/copy/search/workflow), `IssueExtrasService` (notes/attachments/monitors/relationships/history), `AccessService`, `OrganizationService` (default organization and active-membership lookup), `BulkService`, `ProjectBulkService`, custom fields/rules, `FilterService` (advanced/saved-filter query engine), `HistoryService`, `IssueAuditService`, Agile services (`AgileService`, `BacklogService`, `SprintService`, `BoardService`, `BoardConfigService`, `AgileEventService`, `AgileTimelineService`, `AgileReportService`), `ProjectConfigService`, `BugAgingService`, `DashboardService`, import/export services, `ExportService`, notifications, `EntitlementService`, `SummaryService`, `MyViewService`, `ReleaseNotesService`, `StatusCategoryService`, token/password/mail helpers. |
| `web` | Web UI-facing REST controllers under `/api`; `@Transactional` at controller or service boundary; `Dtos.java` records. |
| `api/rest` | Mantis-compatible REST (`/api/rest`), snake_case DTOs in `RestDtos.java`, `RestMapper`, `RestExceptionHandler` (only `com.mantis.api.rest` package) returns `{code,message}`. |
| `api/soap` | MantisConnect-style SOAP endpoint `/api/soap`, WSDL `/api/soap/mantisconnect.wsdl`, `SoapAuthService`, `SoapMapper`, `SoapXml`, `SoapFault`. |
| `security` | `JwtService` (HS256 JWT), `JwtAuthFilter`, `CurrentUser`, `ClientIp`, `LoginThrottle`, `LoginAttemptService`, `TooManyAttemptsException`. |
| `dto` | `Dtos.java` — all web API request/response records. |

**Key design patterns observed:**
- Controllers are thin; services enforce access, entitlements, validation, history, audit and notifications.
- `IssueService.visibleIssues(User, projectId)` provides the reusable JPA `Specification` used by searches, reports, dashboards and exports, ensuring private-issue/project visibility is consistent.
- `FilterService` layers allow-listed advanced predicates/sorts onto the same visibility specification; no raw SQL fragments are accepted from requests.
- Bulk operations call normal single-issue/category/member service methods; issue bulk action runs each issue in its own transaction so partial failures are reported.
- REST/SOAP layers map requests onto the same services and reuse permission/workflow/history/notification behavior.
- Phase 10 reporting uses an append-only ledger (`mantis_agile_issue_event_table`) plus `AgileTimelineService`, reconstructing historical issue state at instants instead of reading current rows. Legacy rows fall back to `IssueHistory` rewind/replay.
- Phase 11 dashboard widgets use `FilterService` for query evaluation and JPA Criteria group-by aggregation (no raw SQL from users). Project configuration sections are stored as validated JSON columns with history rows.
- Phase 13 Steps 2–4 add organization ownership and selected service-level isolation. Step 3 carries validated organization identity and membership role in an immutable `AuthenticatedIdentity` principal inside Spring Security's request context; it does not use an application-owned static tenant `ThreadLocal`. The JWT filter validates active user, enabled organization and current active membership on each request; REST client headers do not select context. Claimless legacy JWTs get context only for exactly one active membership. Switching is JWT-only and issues a new organization-claim JWT. API tokens are organization-scoped and revalidate membership on use. Step 5 adds organization/member APIs, platform metadata administration, and optional SOAP `X-Organization-Id` selection validated against active membership; single-membership SOAP fallback remains. `AccessService` grants OWNER/ADMIN project access only in the active organization; MEMBER continues to use project roles/inheritance; `platformAdmin` does not imply project data access. The legacy `OrganizationService.organizationForUser` assignment fallback is not authorization. Full isolation and organization UI remain incomplete.

## 3. Security Architecture

### 3.1 Authentication
- **Web login:** `POST /api/auth/login` verifies username/password, increments counters, returns JWT (`LoginResponse(token, user)`). JWT expiry 480 minutes (`app.jwt.expiry-minutes`), HS256 signed with `app.jwt.secret`.
- **Password hashing:** BCrypt via `PasswordService`; legacy MantisBT MD5 hashes are accepted and transparently upgraded to BCrypt on successful login (per code/docs; not separately exercised in this review).
- **Stateless security:** `SessionCreationPolicy.STATELESS`; CSRF disabled.
- **JWT filter:** accepts `Authorization: Bearer <jwt>` or API tokens (`Authorization: <api-token>` or `Bearer <api-token>`) when `app.api.token.enabled=true`; validates enabled users and active organization membership. JWT tenant claims are revalidated per request; API tokens resolve only their persisted organization and current membership. SOAP establishes and clears the single-active-membership compatibility identity for each request.
- **Public endpoints:** `OPTIONS /**`, `/api/auth/login`, `/error`, `/api/soap/**` (SOAP body carries credentials), Actuator `/actuator/health/**` and `/actuator/info`, OpenAPI `/v3/api-docs/**` and `/swagger-ui/**` are permitted; all other endpoints (including `/actuator/metrics`) require authentication. WSDL `/api/soap/mantisconnect.wsdl` is served under the permitted `/api/soap/**` prefix.
- **Security headers:** frame deny, referrer `strict-origin-when-cross-origin`, CSP `default-src 'none'; frame-ancestors 'none'`, HSTS (HTTPS only), permissions policy. nginx adds stricter SPA CSP for the Angular frontend.
- **CORS:** origins from `app.cors-origins` (default `http://localhost:4200`; production requires explicit non-wildcard `CORS_ORIGINS`), methods GET/POST/PUT/PATCH/DELETE/HEAD/OPTIONS, exposed `Content-Disposition`, `X-Total-Count` and `X-Correlation-Id`.
- **Production startup safety (`StartupSecurityValidator`, active only in `prod`):** rejects empty/default/placeholder/too-short `JWT_SECRET` (<32) and `ADMIN_PASSWORD`/`DB_PASSWORD` (<12), and empty or wildcard `CORS_ORIGINS`; missing required properties fail startup. `ADMIN_PASSWORD` seeds only an empty user table and never resets an existing password. Production hides server error message/exception/stacktrace/binding details.
- **Correlation/error handling:** `CorrelationIdFilter` (highest precedence) accepts incoming `X-Correlation-Id` only when 1–64 chars of `[A-Za-z0-9._-]`, otherwise generates a UUID; stores it in MDC (`[corr=...]` log pattern) and echoes it. `ApiExceptionHandler` logs unexpected errors server-side and returns generic `500`, preserves Spring `ErrorResponse` 4xx semantics, maps `MaxUploadSizeExceededException` to `413`; secrets/tokens/attachment contents are not logged.

### 3.2 Brute-force protection (login throttle)
- `LoginAttemptService` wraps `LoginThrottle` for every password check: web login, change-password, SOAP login.
- Default: 5 wrong passwords per user+address in a 15-minute window → lock 15 minutes, doubling on subsequent locks up to 24 hours; separate address-wide and user-wide distributed-guessing limits; while locked, checked before password verification and returns HTTP 429 with `Retry-After`; failures while locked don't extend lock; success clears relevant counters.
- **In-memory per instance**: resets on restart and is not shared across a cluster (`application.yml` comment).
- Real client IP relies on `server.forward-headers-strategy` (default `native`, trusting private-range proxies). `LOGIN_THROTTLE_ENABLED` / `LOGIN_MAX_FAILURES` configure it. Disabled in test profile (`LoginThrottleTest` covers logic with fake clock).

### 3.3 API compatibility protections
- `ApiRequestFilter` applies only to `/api/rest/**` and `/api/soap/**`: optional request logging (method/path/status/duration, no bodies/credentials) and per-instance sliding-window rate limit (default 120 requests/minute per authenticated username or remote address; 429 JSON `{"code":429,"message":"Too many requests"}`).
- Feature toggles: `API_REST_ENABLED`, `API_SOAP_ENABLED`, `API_TOKEN_ENABLED` control controller/filter registration via `@ConditionalOnProperty` / config; when disabled, relevant controllers are absent (404) and token auth is not accepted.
- REST error handler returns structured `{code,message}` with status mapping (400/401/403/404/405/409/415/429/500); malformed input and upload errors mapped.
- SOAP hardening: malformed/XXE requests rejected; unsupported operations return SOAP fault; tests cover XXE/malformed rejection (`ApiCompatibilityIntegrationTest`).
- Attachment limit: `spring.servlet.multipart.max-file-size=5MB` / `max-request-size=6MB`; `app.api.attachment.max-size-bytes` default 5,242,880 enforced for web and REST uploads; test profile lowers it to 1024 bytes.

### 3.4 Authorization
- All business endpoints call `AccessService` and/or service-level permission checks; see [FEATURES.md](FEATURES.md) for the detailed role matrix and rules.
- Effective project level: active-organization OWNER/ADMIN gets administrator-level access only to projects in that organization; MEMBER uses an explicit `ProjectUser` row or configured same-organization parent inheritance; platform admin gets no implicit project access.
- Project visibility checks return 404 when the user cannot see the project, 403 when visible but level too low. Invisible private issues return 404.
- Edition/methodology checks use `EntitlementService` (never hardcoded in controllers/components): feature gate → 403, methodology gate → 403, invalid methodology → 400; unknown edition fails fast at startup.
- **Organization roles (Phase 13 Steps 2–5):** `OrganizationMember.role` is `OWNER`/`ADMIN`/`MEMBER` per organization; service validation and the PostgreSQL trigger protect the last active OWNER. ADMIN can manage MEMBER memberships and grant MEMBER only; OWNER can manage organization roles. Legacy users are backfilled into the default org (`access_level >= 90` → OWNER, else MEMBER); legacy access level alone does not grant platform admin. Platform organization metadata endpoints require a platform-admin JWT and never grant tenant project access. REST uses validated JWT organization context; SOAP can explicitly select a member organization with `X-Organization-Id` and retains single-membership fallback. Full module isolation and organization UI are incomplete.

## 4. Frontend Architecture

- Angular 18 standalone components; routes lazy-loaded via `loadComponent` in `frontend/src/app/app.routes.ts`.
- `app.config.ts`: `provideRouter(routes, withComponentInputBinding())`, HTTP client with `authInterceptor`, zone change detection coalescing.
- `AuthService` (root injectable signals): stores token (`mantis.token`) and selected project (`mantis.project`) in `localStorage`; loads user, `/api/meta` labels, project list and `/api/config` on bootstrap; computes `isAdmin` (≥90), `isManager` (manager≥70 in any project), project tree `projectOptions` (parents before children, orphan visibility handling), `currentProject`; exposes label/options helpers.
- `ApiService` centralizes `/api` calls (auth, meta/config, projects/users/users assignments, issues/search/export/aging, notes/attachments/relationships, bulk, custom fields/links/rules, Agile hierarchy/backlog/sprints/boards, reports, dashboards, import/export, project config, filters, etc.).
- `auth.guard.ts`: `authGuard`, `adminGuard`, `agileGuard`, `scrumGuard`, `kanbanGuard`, `selectedAgileGuard`, `selectedProjectGuard`, `selectedProjectManagerGuard`, `developerOrAdminGuard` (guard behavior verified by route usage and tests in `project-features.logic.test.ts`/frontend logic; full guard E2E not run).
- Feature areas: `pages/` (login, dashboard, issue list/view/form, projects, users, account, summary, my-view, release notes, custom fields/rules, project config, board config, bug aging, import/export, dashboards, time report), `agile/` (dashboard, hierarchy/list/issue form, backlog, sprint list/dashboard, scrum board, kanban board, reports), `shared/` (filter bar, bulk bar/components, custom field input, ECharts wrapper, copy setup, summary tables, collapsible panel, import result, icon, etc.), `core/` (services/guards/models/time/bulk parsing/project access logic).
- Pure logic is extracted into `*.logic.ts` and tested with Node's test runner; details in [FRONTEND.md](FRONTEND.md).

## 5. Configuration

Actual config source: `backend/src/main/resources/application.yml`, profile override `backend/src/main/resources/application-prod.yml` (`SPRING_PROFILES_ACTIVE=prod`), and test override `backend/src/test/resources/application-test.yml`.

| Setting | Default / current value | Notes |
|---|---|---|
| `server.port` | `8080` | |
| `server.forward-headers-strategy` | `FORWARD_HEADERS_STRATEGY:native` | Needed behind nginx for real client IP |
| `spring.datasource.url` | `DB_URL:jdbc:postgresql://localhost:5432/mantis` | Dev default; compose passes container DB URL |
| `spring.datasource.username/password` | `DB_USER:postgres` / `DB_PASSWORD:root` | Dev defaults; compose uses `POSTGRES_USER/POSTGRES_PASSWORD` (`mantis` default) |
| `spring.jpa.hibernate.ddl-auto` | `JPA_DDL_AUTO:update` (dev) | Production file forces `validate` |
| `spring.jpa.open-in-view` | `false` | |
| `spring.flyway.enabled` | `FLYWAY_ENABLED:true` | baseline-on-migrate=true, baseline-version=0, locations `classpath:db/migration`; prod forces enabled + validate-on-migrate |
| `spring.jackson`/multipart limits | 5MB file / 6MB request | Prod file repeats 5MB/6MB |
| `spring.mail.*` | localhost:25 dev; prod env `MAIL_HOST:587`, auth/starttls via env | Mail sending gated by `app.mail.enabled` |
| `app.jwt.secret` | `${JWT_SECRET:change-this-secret...}` dev placeholder | **Required, no default in prod**; validator rejects weak/placeholder |
| `app.jwt.expiry-minutes` | 480 | |
| `app.security.login-throttle.*` | env `LOGIN_THROTTLE_ENABLED:true`, max-failures 5, window 15m, lock 15m | In-memory per instance |
| `app.base-url` | `APP_BASE_URL:http://localhost:4200` dev | **Required in prod** (`${APP_BASE_URL}`) |
| `app.mail.enabled` | `MAIL_ENABLED:false` | |
| `app.time-tracking.enabled` | `TIME_TRACKING_ENABLED:true` | |
| `app.reports.timezone` | `REPORTS_TIMEZONE:UTC` | Sprint day boundaries/timezone-sensitive reports |
| `app.reports.default-history-days` / `max-history-days` / `max-chart-points` | 365 / 1825 / 60 (env overridable) | |
| `app.reports.status-categories` | `{}` | Optional map status id → category; defaults come from `StatusCategoryService` |
| `app.subscription.edition` | `SUBSCRIPTION_EDITION:PREMIUM` | BASIC/ADVANCED/PREMIUM; unknown fails fast |
| `app.cors-origins` | `CORS_ORIGINS:http://localhost:4200` dev | **Required in prod**; empty/wildcard rejected there |
| `app.api.rest.enabled` / `soap.enabled` / `token.enabled` | true / true / true (env) | |
| `app.api.logging.enabled` | `API_LOGGING_ENABLED:false` | Prod/compose default also false |
| `app.api.rate-limit.enabled` / `requests-per-minute` | true / 120 (env) | `/api/rest`, `/api/soap` only |
| `app.api.attachment.max-size-bytes` | `API_ATTACHMENT_MAX_BYTES:5242880` | |
| `app.seed.admin-username/password/email` | `ADMIN_USERNAME:administrator` / `ADMIN_PASSWORD` (dev default `root`; required in prod) / `ADMIN_EMAIL:root@localhost` | Admin seeded only if user table empty; seeded admin gets explicit `platform_admin=true` + default-org `OWNER` membership |
| `app.seed.sample-data` | `SEED_SAMPLE_DATA:true` (dev); prod forces `false` | Seeds Sample Project (attached to default org)/General only if project table empty; default org is ensured at startup |
| `management.endpoints.web.exposure.include` | `health,info,metrics` (prod; Actuator deps added) | `show-details: never`; liveness/readiness probes enabled in prod |
| `management.health.mail.enabled` | `MAIL_HEALTH_ENABLED:false` | Optional SMTP does not fail health/readiness by default |
| `logging.pattern.*` | includes `[corr=%X{correlationId:-}]` | Correlation id in logs |
| `server.error.include-*` (prod) | message `never`, exception/stacktrace/binding false | Avoids error detail leakage |

**Test profile (`application-test.yml`):** H2 in-memory `jdbc:h2:mem:...;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE`, driver `org.h2.Driver`, user `sa`, `ddl-auto=create-drop`, H2Dialect, Flyway disabled, login throttle disabled, mail disabled, API rate limit disabled, attachment limit 1024 bytes. Individual tests use `@DynamicPropertySource` for unique H2 db names and sometimes custom properties (edition, API limit etc.).

## 6. Data Flow / Transactions

- **Issue writes:** controller → `IssueService` (permission, validation) → entity changes → `HistoryService.log` → `IssueAuditService` timestamps/users + `AgileEventService` event recording → `CustomFieldService` value validation/persistence (when applicable) → notification recipients/messages prepared in transaction → after commit async `MailDispatcher` sends.
- **Status/workflow:** `IssueService.changeStatus` requires developer; applies status/resolution/handler/duplicate rules, records history/audit/events, and notifies. Resolved/closed issues are locked for ordinary updates except manager overrides.
- **Bulk issue actions:** `BulkService.run` requires no extra cross-issue permission bypass; loops IDs, invokes normal single-issue methods in separate transactions; failures collected as `BulkFailure(issueId, message)` while successes count. Max 200 IDs.
- **Project bulk setup:** `ProjectBulkService` wraps one request in one transaction; row-level problems are skipped and returned as `RowMessage`; handles categories, versions, members, remove-members and copy-from.
- **Import/export:** `ExcelImportExportService` writes Apache POI XLSX workbooks with header sheets; preview parses/validates and returns a report + job; execute applies parent-before-child in per-row transactions with `TransactionTemplate`, records `ImportJob` with checksum/idempotency/external keys, rejects execution if workbook changed after preview; job errors downloadable as workbook. Legacy CSV/SpreadsheetML exports remain in `ExportService`.
- **Reports/dashboards:** aggregate in database via JPA Criteria/CriteriaQuery over the visibility specification; Agile reports derive historical figures from event ledger timelines; summary/roadmap/changelog use visibility-aware search specifications.

## 7. Deployment, CI and Observability

### Docker / nginx (implemented; runtime unverified locally)
- `backend/Dockerfile`: Maven build stage + JRE 17 Alpine runtime, non-root `spring` user, Actuator healthcheck; `backend/.dockerignore`. Built image not executed locally (Docker unavailable).
- `frontend/Dockerfile`: multi-stage Node 20 build (`npm ci`, `npm run build`) → `nginx:1.27-alpine`; copies `nginx.conf` and `dist/mantis-frontend/browser`; adds container healthcheck; `frontend/.dockerignore`.
- `frontend/nginx.conf`: serves SPA with `try_files ... /index.html`; proxies `/api/` to `http://backend:8080/api/`; sets security headers (CSP, X-Frame-Options DENY, referrer, permissions policy, HSTS); hides duplicate headers from backend; forwards `X-Correlation-Id: $request_id`; `client_max_body_size 10m`; 300s read timeout. No `/actuator` proxy.
- `docker-compose.yml`: full three-service stack — `postgres:16` (env `POSTGRES_DB/USER/PASSWORD` from `.env`, named volume `pgdata`, `pg_isready` healthcheck), `backend` (prod profile, container `DB_URL`, required `POSTGRES_PASSWORD`/`JWT_SECRET`/`ADMIN_PASSWORD`/`CORS_ORIGINS`/`APP_BASE_URL`, waits for postgres healthy, backend healthcheck), `frontend` (nginx, waits for backend healthy, host port `8081` default). Runtime **not executed locally** during Phase 12; CI has Docker build + compose smoke job.
- `.env.example`: required compose/prod variables documented (`POSTGRES_DB/USER/PASSWORD`, `JWT_SECRET`, `ADMIN_USERNAME/PASSWORD/EMAIL`, `CORS_ORIGINS`, `APP_BASE_URL`, host port mappings, mail/API/rate-limit switches with safe defaults). `API_LOGGING_ENABLED` defaults false.

### GitHub Actions
`.github/workflows/ci.yml` — triggers on pushes to `main`, `phase-2`, `phase-*`, `feature/**`, all pull requests, and manual dispatch; concurrency cancels in-progress runs per ref.

| Job | What it runs | Local equivalent / caveat |
|---|---|---|
| `backend` | PostgreSQL 16 service; creates `mantis_it` + `mantis_it_upgrade`; JDK 17; `mvn -B -ntp -Ppostgres-it verify` | Step 2: 168 H2 tests + 10 PG ITs verified locally using JDK 21 + PostgreSQL 18.4; GitHub job/PG16/JDK17 not executed |
| `frontend` | Node 20; `npm ci`; `npm test`; `npm run build` | `npm test` (78) and build verified locally on Node 22 |
| `e2e` | PostgreSQL 16 + packaged backend with sample data + `e2e_reporter` fixture; Node 20; Chromium install; `npx playwright test --project=chromium`; uploads report/backend log on failure | Equivalent Chromium suite verified locally (40 passed, 5 skipped) with backend jar + PostgreSQL 18.4; GitHub job not executed |
| `importer` | Python 3.12; installs `pgserver psycopg2-binary pymysql`; runs `python -m unittest test_importer -v` | **Not run locally** (missing Python deps); MySQL-source test not in CI; not executed on GitHub |
| `docker` | Builds backend/frontend images; `docker compose config --quiet`; `docker compose up -d --build` with required env; waits for backend health; verifies frontend/proxy/login; tears down | **Not run locally** (Docker absent); workflow not executed on GitHub |

`.github/workflows/release.yml` (new): on `v*` tags or manual dispatch, builds/pushes `bugtracker-backend` and `bugtracker-frontend` images to GHCR and (for tags) creates a GitHub release with generated notes. **Not executed.**

### Observability and production hardening
- Actuator dependency and springdoc 2.6.0 added to `pom.xml`.
- Endpoints: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` (public; details never shown; probes enabled in prod; optional mail health disabled by default via `MAIL_HEALTH_ENABLED=false`), `/actuator/info` (public), `/actuator/metrics` and metric paths (authenticated), `/v3/api-docs` (public; verified OpenAPI 3.0.1 with 148 paths locally), `/swagger-ui/**` (public). `OpenApiConfig` sets title/version/description and JWT bearer security scheme.
- `CorrelationIdFilter` log correlation with safe header validation and response echo; nginx forwards `$request_id`.
- Live prod startup verification (PostgreSQL 18.4, Phase 12 at V3): strong env starts with Flyway V1–V3, 32 app tables + history, 1 admin only, no sample project; login works; correlation header present; metrics 401 unauthenticated / 200 authenticated; restart with changed `ADMIN_PASSWORD` does not reset existing admin password; missing required env fails startup; weak/default/placeholder/wildcard rejection covered by `StartupSecurityValidatorTest` (4 tests) and `CorrelationIdFilterTest` (2 tests). **Phase 13 Step 2 V4** was verified only via disposable PostgreSQL 18.4 IT databases (fresh schema 34 `mantis_%` tables + `validate`; legacy fixture upgrade/backfill/idempotence), not yet live prod or the real `mantis` database.
- **Remaining limitations:** login throttle and API rate limiting are in-memory per instance; no refresh-token/revocation for JWTs (API tokens revocable); no Prometheus registry/OTel/structured JSON logging (Actuator JSON metrics only); generic 500 body/413 behavior implemented but no dedicated live test executed; SMTP/real mail delivery unverified; backup scheduling/retention external (scripts + runbook).
- Configured CI/Playwright/browser caveats: final Playwright run Chromium only; Firefox/WebKit not rerun after final fix; no Angular TestBed component specs; nginx production proxy not browser-tested locally. Full evidence in [TESTING.md](TESTING.md).
