# MantisBT 2.28.4 → Java (Spring Boot) + Angular + PostgreSQL

Port of the core of the PHP bug tracker MantisBT to:

| Layer | Technology |
|-------|-----------|
| Backend | Java 17, Spring Boot 3.3, Spring Data JPA (Hibernate), Spring Security + JWT, Flyway, Actuator, springdoc OpenAPI |
| Frontend | Angular 18 (standalone components, lazy routes) |
| Database | PostgreSQL 16 – Flyway migrations `V1`–`V3` manage the schema; production validates with `ddl-auto=validate` |

For production configuration, deployment, migrations, observability, backup/restore and release procedures see [`docs/PRODUCTION_RUNBOOK.md`](docs/PRODUCTION_RUNBOOK.md). For current architecture, feature inventory, and test evidence see [`BUGTRACKER_AI_SKILL.md`](BUGTRACKER_AI_SKILL.md) and [`docs/ai/`](docs/ai/).

## Run

```bash
# Development database (PostgreSQL 16; POSTGRES_PASSWORD is required by compose,
# POSTGRES_DB/POSTGRES_USER default to mantis). Use a local .env or exported env vars;
# never deploy with the development defaults.
docker compose up -d postgres

# Backend on :8080 (development profile: Flyway V1–V3 + Hibernate auto-update).
# Either match the compose DB/user/password via DB_URL/DB_USER/DB_PASSWORD,
# or rely on the local-dev defaults (localhost:5432/mantis, postgres/root).
cd backend && mvn spring-boot:run

# Frontend on http://localhost:4200 (proxies /api to :8080)
cd frontend && npm install && npm start
```

Login: `administrator` / `root` in the development profile (`application.yml`); the admin is created **only** when the user table is empty and a restart never resets its password. Change the development defaults before any shared use. A "Sample Project" is seeded only when `SEED_SAMPLE_DATA=true` (development default). Administrators see every project; every other user only sees the projects they are added to (*Manage Projects → Members*).

Configuration is via environment variables (see `.env.example` and [`docs/PRODUCTION_RUNBOOK.md`](docs/PRODUCTION_RUNBOOK.md)): database `DB_URL DB_USER DB_PASSWORD`, `JWT_SECRET`, `CORS_ORIGINS`, `APP_BASE_URL`, `ADMIN_PASSWORD`, plus the `API_*` variables for the REST/SOAP layer.

### Production profile and full Docker stack

The `prod` Spring profile (`backend/src/main/resources/application-prod.yml`) has **no secret defaults**: it requires `DB_URL/DB_USER/DB_PASSWORD`, `JWT_SECRET`, `ADMIN_PASSWORD`, `CORS_ORIGINS`, `APP_BASE_URL`; rejects weak/default/placeholder secrets and wildcard CORS at startup; disables sample data; and verifies the schema with `ddl-auto=validate` instead of auto-updating it.

`docker-compose.yml` defines the full stack: PostgreSQL 16, backend built from `backend/Dockerfile` (non-root JRE, Actuator healthcheck), and the Angular frontend served by nginx (`frontend/Dockerfile`). Copy `.env.example` to `.env`, replace every secret, then run `docker compose up -d --build`; the backend API is on `:8080` and the frontend on `:8081`. Docker runtime was **not executed locally** during Phase 12 (no Docker engine on the verification machine); CI contains image-build and compose-smoke jobs.

Observability/API contract endpoints: `/actuator/health` (public liveness/readiness probes), `/actuator/info`, `/actuator/metrics` (authenticated), `/v3/api-docs` and `/swagger-ui/**` (OpenAPI + Swagger UI). Every response carries `X-Correlation-Id` and logs include the correlation id.

## What was migrated (PHP → Java)

| MantisBT (PHP) | Java |
|---|---|
| `admin/schema.php` (ADOdb, 34 tables) | JPA entities in `domain/` – Hibernate generates the DDL. Table/column names kept (`mantis_bug_table`, `handler_id`, `date_submitted` …) |
| `core/constant_inc.php` enums (status 10…90, priority, severity, access levels) | `domain/Lookups.java` – **same integer values**, served to Angular at `/api/meta` |
| `core/access_api.php` | `service/AccessService` – administrators everywhere, membership-based project access for everybody else |
| `core/bug_api.php`, `bug_report.php`, `bug_update.php`, `bug_change_status_page.php` | `service/IssueService` – create / update / status workflow / delete, auto-assign, reopen → resolution "reopened", read-only resolved issues, private issues |
| `core/bugnote_api.php` | `IssueExtrasService` notes (public/private) |
| `core/file_api.php` | attachments stored in DB (`bytea`), 5 MB limit, served as download only |
| `core/history_api.php` | `HistoryService` – every change logged, shown with readable labels |
| `core/relationship_api.php`, monitor, tag, news, category, version, project_user_list | entities + controllers |
| `core/filter_api.php` / `view_all_bug_page.php` | `IssueService.search` (JPA Specification) + issue list page |
| `login.php`, MD5 passwords | JWT login; **legacy MD5 hashes are accepted and upgraded to BCrypt on first login** |
| `summary_page.php` | `/api/summary` dashboard |
| Smarty-less PHP pages | Angular pages: Dashboard, View Issues, Report/Edit Issue, Issue view, Manage Projects (details/categories/versions/members/news), Manage Users, Account |

Deliberate differences: `bug_table` + `bug_text_table` and `bugnote` + `bugnote_text` are merged into one entity each; "no handler" is `NULL` instead of `0`; real foreign keys are created.

## MantisBT parity scope

Phases 1–11 added many features beyond the initial core (project hierarchy/inheritance, bulk project setup, Mantis-compatible REST/SOAP subset + API tokens, saved filters/advanced query, custom fields and per-issue-type rules, Agile hierarchy/Scrum/Kanban/reports, editions/entitlements, project configuration, bug aging, audit columns, custom dashboards, XLSX import/export, overview/release notes/summary reports). Full MantisBT 2.28.4 parity is **not** implemented: saved-filter parity gaps, sponsorship, plugin system, LDAP, RSS, wiki, full localisation and full MantisConnect REST/SOAP coverage remain absent or partial. See [`docs/ai/FEATURES.md`](docs/ai/FEATURES.md) and [`docs/ai/STATUS.md`](docs/ai/STATUS.md) for the evidence-based inventory.

## Phase 2 (done)

### E-mail notifications
Sent on: new issue, issue update / status change / assignment, new note. Recipients are the reporter, the handler and
everyone monitoring the issue – never the person who made the change, never users who switched notifications off
(*My Account*), and never users who may not see the issue (private issues / private notes).
Mails are sent asynchronously **after** the database commit; an SMTP failure never breaks the user's request.
Disabled by default. Enable with environment variables:

```
MAIL_ENABLED=true  MAIL_HOST=smtp.example.com  MAIL_PORT=587  MAIL_USER=...  MAIL_PASSWORD=...
MAIL_AUTH=true  MAIL_STARTTLS=true  MAIL_FROM=mantis@example.com  APP_BASE_URL=https://bugs.example.com
```

### Custom fields
Administrator defines fields (*Custom Fields* page); a project manager links them to projects
(*Manage Projects → Custom fields* or directly from *Custom Fields*). All 11 Mantis types: string, text area, integer, decimal, e-mail, date,
enumeration, list, radio, checkbox, multi-select. Per field: visible-from / editable-from access level, required on
report / update, min/max length (or value), regular expression, default value. Values are validated on the server and
changes are written to the issue history. The importer (`tools/import_mantis.py`) copies definitions, project links
and values from a live MantisBT database.

### Saved filters
Users can save current issue search criteria (status, priority, severity, category, assignee, text search, hide closed, sorting)
as named private or shared public filters. Quick one-click selection and application directly from the *View Issues* filter bar.
Persisted in `mantis_filters_table`.

### CSV and Excel export
Export current filtered issue lists to:
* **CSV** (`.csv`): Standard RFC 4180 format with UTF-8 BOM so Microsoft Excel and Google Sheets open special characters seamlessly.
* **Excel** (`.xls`): SpreadsheetML 2003 XML format with native styling (bold headers, colored header row, correct column widths and data types).

## Phase 3 (in progress)

### Bulk actions, move and copy issue
* **View Issues**: tick issues in the first column, choose an action, *Apply*. Actions: assign, change status / resolve / close,
  priority, severity, visibility, category, "fixed in" / target version, sticky, add note, add / remove tags, move, copy, delete
  (max. 200 issues per request).
* Each issue is processed in **its own transaction** through the normal single-issue code, so permissions, workflow rules,
  history entries and e-mails are exactly the same as for a manual edit. Issues that fail (no access, read-only ...) are listed
  with the reason; the others are still done.
* **Move** (issue page → *Move / Copy…*): the issue keeps its number and history. Category is matched by name, the assignee is removed
  if he is not a developer in the target project, custom field values the target project does not use are dropped.
  Needs *developer* in the source and *reporter* in the target project.
* **Copy**: creates a new issue (status *new*, you as reporter, unassigned) incl. tags and custom fields; optionally copies notes and
  files and links it as "related to" the original.

### Time tracking
Developers can log time spent on a note (`1:30`, `90`, `1.5h`); the issue shows the total. Managers get a **Time Report** page
(per project and period, totals per user, CSV export). Same access rules as Mantis (view / edit: developer, report: manager).
On by default; `TIME_TRACKING_ENABLED=false` switches it off. The importer copies existing `time_tracking` values.

## Phase 4

### Project hierarchy (sub-projects)
A project can have a parent (*Manage Projects → Details*, administrator). The project selector shows the tree.

* Selecting a project shows the issues of **its sub-projects too** (list, export, dashboard, saved filters).
* With *inherit from parent* switched on (default) a sub-project also uses the parent's **categories, versions and
  custom fields** (shown as "(inherited)", editable only in the parent) and the **membership/role** a user has in the
  parent (so members of a parent project can see its sub-projects).
* Cycles are rejected; a project with sub-projects cannot be deleted.
* One parent per project (Mantis allowed several; the importer keeps the first and reports the others).
* `tools/import_mantis.py` reads `project_hierarchy` and sets parent + inherit flag.

### Project access and roles
* **Administrators** see and manage every project.
* Everybody else sees a project **only when they are a member of it** (*Manage Projects → Members*). The
  public/private flag is kept for Mantis data compatibility, but it does not grant access on its own: adding a user
  to one project can never expose the other projects of the installation.
* An administrator can grant any project role (viewer, reporter, updater, developer, manager). A project **manager**
  can add or change members up to their own role, but can never grant administrator and can never change/remove a
  member whose role is higher than their own.
* In practice: the administrator grants a lead/manager access to a project, that manager grants developers access
  to the same project, and a developer only sees the projects he was added to.
* **Upgrading an existing installation:** a user who could previously see a public project through their global
  level now needs a membership row. Add the users under *Members* (the Mantis importer already imports
  `mantis_project_user_list`).

## Phase 5: bulk project setup

For projects with hundreds of forms / many team members. *Manage Projects → (select project)*, manager role required.

| Where | What |
|---|---|
| **Categories → Bulk add** | paste a column from Excel (or upload .csv/.tsv/.txt), one category per line, optional 2nd column = default assignee. Up to 5000 rows. Existing names are skipped (assignee updated if given), duplicates and names that exist in a parent project are reported. |
| **Versions → Bulk add** | same, columns: version, description, released, obsolete |
| **Members → Bulk onboard** | **paste/upload a list** (`username` or e-mail + role: viewer / reporter / updater / developer / manager, default role for lines without one), **pick users** from a list with a role, or manage **current members** (remove selected, change role of selected). Administrators can also **create users that do not exist yet** (needs e-mail; one initial password for the batch). Roles above your own cannot be granted. |
| **Copy setup** | copy categories, versions, members & roles and custom fields from another project |

* One request = one transaction; a row with a problem (unknown user, name too long ...) is skipped and listed with its row number, the rest is applied.
* Column separator: *Auto* uses tabs when pasting from Excel and otherwise treats a whole line as one value, so names like `Form 12, Part B` stay intact. Quoted CSV is supported.
* Sample files: `docs/bulk-templates/`.

### Still open
Localisation.

## Phase 6: MantisBT REST & SOAP API compatibility

External tools can use a Mantis-compatible API in addition to the existing web UI. The layer translates
requests and reuses the normal services, so project permissions, private issues/notes, workflow, history and
notifications are enforced exactly as in the UI.

* **REST** under `/api/rest/**` (JSON, `snake_case` fields): users, projects/categories/versions, issue
  search/CRUD, notes, attachments, relationships, tags and monitors.
* **SOAP** (MantisConnect) at `/api/soap`, WSDL at `/api/soap/mantisconnect.wsdl`: `mc_version`, `mc_login`,
  `mc_projects_get_user_accessible`, `mc_project_get_issues`, `mc_issue_get`, `mc_issue_add`, `mc_issue_update`,
  `mc_issue_delete`, `mc_issue_notes_get`, `mc_issue_note_add`.
* **API tokens** for long-lived integrations (`/api/tokens`); only SHA-256 hashes are stored, the raw token is
  shown once. `Authorization: Bearer <jwt-or-token>`.
* Config: `API_REST_ENABLED`, `API_SOAP_ENABLED`, `API_TOKEN_ENABLED`, `API_LOGGING_ENABLED`,
  `API_RATE_LIMIT_ENABLED`, `API_RATE_LIMIT_RPM`, `API_ATTACHMENT_MAX_BYTES`.
* Tests: `cd backend && mvn -B -ntp test` (full backend suite: 24 classes, 165 tests, H2 in PostgreSQL mode; real PostgreSQL fresh/upgrade tests via `mvn -B -ntp -Ppostgres-it verify`). The API compatibility tests are `ApiCompatibilityIntegrationTest` (23), `ApiDisabledIntegrationTest` (3), `ApiRateLimitIntegrationTest` (1). See [`docs/ai/TESTING.md`](docs/ai/TESTING.md).

Full endpoint list, compatibility matrix, examples, Postman collection and limitations:
[`docs/API_COMPATIBILITY.md`](docs/API_COMPATIBILITY.md).

## Schema and migrations

Flyway migrations live in `backend/src/main/resources/db/migration/`: `V1__phase10_agile_reports.sql`, `V2__phase11_dashboards_import_export.sql`, and the Phase 12 complete additive baseline `V3__phase12_complete_schema_baseline.sql` (32 application tables/columns/indexes/guarded foreign keys created with `IF NOT EXISTS`/guarded checks; no `DROP` or destructive statements). V1/V2 checksums are unchanged.

* **Development:** Flyway applies pending migrations, then Hibernate `JPA_DDL_AUTO=update` (default) keeps the convenience workflow.
* **Production:** Flyway applies/validates migrations and Hibernate runs with `ddl-auto=validate`; any schema mismatch fails startup.
* Existing, imported, Phase 10 or Phase 11 databases keep their Flyway history and data; V3 adds missing columns/tables/indexes additively. Do not edit already-applied migrations. See [`docs/ai/DATABASE.md`](docs/ai/DATABASE.md) and [`docs/PRODUCTION_RUNBOOK.md`](docs/PRODUCTION_RUNBOOK.md) for upgrade and backup/restore procedures.

## Tests

```bash
# Backend unit/Spring-context suite on H2 (PostgreSQL mode)
cd backend && mvn -B -ntp test

# Real PostgreSQL Flyway fresh + upgrade integration tests (explicit profile)
# Set PG_IT_URL / PG_IT_UPGRADE_URL / PG_IT_USER / PG_IT_PASSWORD to two disposable DBs first.
cd backend && mvn -B -ntp -Ppostgres-it verify

# Frontend logic tests and production build
cd frontend && npm test && npm run build

# Playwright browser tests (Chromium; needs running backend + seeded Postgres; see playwright.config.ts)
cd frontend && npx playwright test --project=chromium
```

Phase 12 evidence (2026-12-24, local PostgreSQL 18.4 while CI/compose target PostgreSQL 16): backend 24 classes / **165 tests** pass; **6** real-PostgreSQL integration/upgrade tests pass; frontend **78** logic tests pass and production build succeeds; Playwright Chromium **40 passed, 5 intentionally skipped**; backup/restore verified with attachment bytes. Not verified locally: Docker runtime/compose, GitHub Actions execution, importer tests (missing Python deps locally), final Firefox/WebKit Playwright run. Full details, commands and caveats are in [`docs/ai/TESTING.md`](docs/ai/TESTING.md).

Importer tests (`tools/tests`) run against embedded PostgreSQL and a MySQL server in CI/with local dependencies; see `tools/IMPORT.md`. The importer copies a live MantisBT 2.x database and reconciles source and target; historical scale claims in `tools/IMPORT.md` were not rerun in Phase 12.

## Important notes
* **Backend and frontend build cleanly**; automated suites listed above pass as recorded in [`docs/ai/TESTING.md`](docs/ai/TESTING.md).
* Existing databases: use the production profile so Flyway runs pending additive migrations and Hibernate validates; new columns carry DDL defaults so existing rows stay valid. Always back up and rehearse on a copy first (`scripts/backup-postgres.sh`, `scripts/restore-postgres.sh`).
* Production rejects default/placeholder JWT, admin and DB secrets and wildcard CORS at startup; the admin password is only used to seed an empty user table and is never reset on restart.
* To import existing MantisBT data, use `tools/import_mantis.py`; see `tools/IMPORT.md`.


## Login protection and security headers

* **Login throttling** (`LoginAttemptService`) protects every place a password is checked: web login, change password and
  SOAP login. Per user + address 5 wrong passwords in 15 minutes lock that combination for 15 min, then 30, 60 ... up to
  24 h; one address trying many users and distributed guessing against one user are limited as well. The answer is
  HTTP 429 with `Retry-After`. Settings: `LOGIN_THROTTLE_ENABLED`, `LOGIN_MAX_FAILURES`, `app.security.login-throttle.*`.
  State is in memory: it resets on restart and is per instance.
* Behind nginx / a load balancer keep `FORWARD_HEADERS_STRATEGY=native` (default) so the real client address is used.
  Only private-range proxies are trusted, a client cannot spoof `X-Forwarded-For` when it connects directly.
* The API sends `Content-Security-Policy: default-src 'none'`, `X-Frame-Options: DENY`, a referrer and permissions policy
  and HSTS (HTTPS only); `frontend/nginx.conf` adds a strict CSP for the Angular app.


## Data migration from a live MantisBT

`tools/import_mantis.py` copies a live MantisBT 2.x database (MySQL / MariaDB / PostgreSQL) into this application and then
reconciles source and target (counts, per-project / per-status figures and a content digest of every issue and note).
It has end-to-end tests under `tools/tests` against PostgreSQL and MySQL (run in CI for PostgreSQL); they were **not rerun locally during Phase 12** because the Python test dependencies were not installed. Historical scale results (50,000 issues / 300,000 notes / 500,000 history rows) are recorded in `tools/IMPORT.md` and were not re-measured in Phase 12. See `tools/IMPORT.md`.


## My View, Roadmap and Changelog

* **My View** (`/my-view`, the Mantis landing page): boxes with the 10 newest issues and the total - assigned to me, reported by me,
  resolved and waiting for my verification, monitored by me, unassigned (only for people who can assign), modified in the last
  7 days. Follows the project selector.
* **Roadmap**: unreleased, non-obsolete versions with the issues whose *target version* is that version, progress bar
  (resolved / total), resolved issues struck through. Soonest version first.
* **Changelog**: resolved / closed issues grouped by their *fixed-in version*, newest version first.
* Versions are matched per project, ignoring case and blanks. Selecting a project includes its sub-projects. The pages use the
  normal search rules, so private issues / projects never show up for people who may not see them.
* `GET /api/my-view`, `/api/roadmap`, `/api/changelog` (all take an optional `projectId`).


## Summary report

`/summary` (Mantis summary page, follows the project selector): totals; issues by status, severity, priority, resolution,
category and (for all projects) project; by **developer** and by **reporter** (open / resolved / closed); **opened vs resolved**
in the last 1, 2, 3, 7, 30, 60, 90, 180 and 365 days with the balance; **open issues by age**; the 10 **longest open** and the
10 **most active** (most public notes) issues. `GET /api/reports/summary?projectId=`.

* Everything is aggregated in the database (GROUP BY / COUNT), so it works for very large installations, and every query carries
  the visibility rules of the normal search: private issues and projects are never counted for people who may not see them.
* "Resolved" comes from the history (a change of the status to resolved / closed inside the period), the same way Mantis does it,
  so imported history is used as well.
* The small dashboard numbers stay at `GET /api/summary`.
