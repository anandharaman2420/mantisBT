# Frontend Guide

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [ARCHITECTURE.md](ARCHITECTURE.md) · [API.md](API.md) · [FEATURES.md](FEATURES.md) · [TESTING.md](TESTING.md)

**Snapshot:** 2026-12-24, Phase 12 working tree (uncommitted) on top of branch `feature/phase-11-project-controls`, base revision `ecc0638`.

## 1. Stack and Build Configuration

| Item | Verified from `frontend/` |
|---|---|
| Framework | Angular `^18.2.0`, standalone components, lazy `loadComponent` routes |
| Language | TypeScript `~5.5.4` |
| Reactivity/HTTP | RxJS `~7.8.0`; signals in `AuthService` / `FeatureService` |
| Charts | ECharts `^5.6.0` via `shared/echart.component.ts` |
| Dev server | `npm start` → `ng serve --proxy-config proxy.conf.json` on `:4200`; proxies `/api` → `http://localhost:8080` |
| Node logic tests | `npm test` → `node --experimental-strip-types --no-warnings --test src/app/pages/*.logic.test.ts` |
| Production build | `npm run build` → `ng build`; output consumed from `dist/mantis-frontend/browser` by `frontend/Dockerfile` |
| Playwright | `@playwright/test ^1.66.0` dev dependency; scripts `test:e2e` / `test:e2e:chromium`; `playwright.config.ts` defines chromium/firefox/webkit projects with `webServer` auto-starting `npm start` (reuseExistingServer when not CI), reporters (HTML/line) and traces/screenshots on failure; CI runs Chromium (see [TESTING.md](TESTING.md)) |
| Container | `frontend/Dockerfile`: Node 20 build stage → `nginx:1.27-alpine`; healthcheck `wget -qO- http://localhost/`; `frontend/.dockerignore`; `frontend/nginx.conf` serves SPA, proxies `/api/` to `http://backend:8080/api/`, adds security headers, forwards `X-Correlation-Id: $request_id`, allows 10m uploads. Runtime not executed locally (Docker absent). |

`frontend/angular.json` builds the production configuration without inline critical CSS (`inlineCritical=false`), matching the nginx CSP that permits only same-origin scripts and `'unsafe-inline'` styles.

## 2. Route Map (`frontend/src/app/app.routes.ts`)

The `/login` route is public. Every shell route below is a child of the `''` layout route protected by `authGuard`; the wildcard redirects to `''`. **Do not duplicate entitlement/access checks only in the UI** — backend services remain the security boundary.

| Path | Component | Additional guard(s) | Purpose |
|---|---|---|---|
| `/login` | `pages/login.component.ts` | none | Sign in |
| `/` | `pages/dashboard.component.ts` | `authGuard` | Standard dashboard/summary |
| `/summary` | `pages/summary.component.ts` | `authGuard` | Summary report page |
| `/my-view` | `pages/my-view.component.ts` | `authGuard` | My View boxes |
| `/roadmap` | `pages/release-notes.component.ts` (`kind: roadmap`) | `authGuard` | Roadmap by version |
| `/changelog` | `pages/release-notes.component.ts` (`kind: changelog`) | `authGuard` | Changelog by version |
| `/issues` | `pages/issue-list.component.ts` | `authGuard` | Search/filter/sort issues |
| `/report` | `pages/issue-form.component.ts` | `authGuard` | Create issue |
| `/issues/:id` | `pages/issue-view.component.ts` | `authGuard` | Issue detail, notes, files, relations, history |
| `/issues/:id/edit` | `pages/issue-form.component.ts` | `authGuard` | Edit issue |
| `/agile` | `agile/agile-dashboard.component.ts` | `agileGuard` | Agile overview |
| `/agile/epics`, `/agile/stories`, `/agile/tasks`, `/agile/subtasks` | `agile/agile-list.component.ts` (`data.kind`) | `agileGuard` | Work-item lists by type |
| `/agile/hierarchy`, `/agile/hierarchy/:id` | `agile/agile-hierarchy.component.ts` | `agileGuard` | Epic/issue hierarchy |
| `/agile/backlog` | `agile/backlog.component.ts` | `scrumGuard` | Product Backlog |
| `/agile/sprints` | `agile/sprint-list.component.ts` | `scrumGuard` | Sprint list |
| `/agile/sprints/:id` | `agile/sprint-dashboard.component.ts` | `scrumGuard` | Sprint dashboard |
| `/agile/scrum-board` | `agile/scrum-board.component.ts` | `scrumGuard` | Scrum board |
| `/agile/kanban-board` | `agile/kanban-board.component.ts` | `kanbanGuard` | Kanban board |
| `/agile/reports` | `agile/reports.component.ts` | `agileGuard` | Agile reports |
| `/projects` | `pages/projects.component.ts` | `authGuard` | Project details, categories, versions, members, news, bulk setup |
| `/dashboards` | `pages/dashboards.component.ts` | `selectedAgileGuard` | Custom dashboards |
| `/import-export` | `pages/import-export.component.ts` | `selectedProjectGuard` | Excel template/export/import |
| `/bug-aging` | `pages/bug-aging.component.ts` | `authGuard` | Bug aging report |
| `/project-config` | `pages/project-config.component.ts` | `authGuard` | Project configuration sections |
| `/board-config` | `pages/board-config.component.ts` | `selectedAgileGuard` | Board columns/WIP config |
| `/custom-field-rules` | `pages/custom-field-rules.component.ts` | `selectedProjectManagerGuard` | Per-project/issue-type custom field rules |
| `/users` | `pages/users.component.ts` | `adminGuard` | User administration |
| `/custom-fields` | `pages/custom-fields.component.ts` | `developerOrAdminGuard` | Global custom field definitions |
| `/time-report` | `pages/time-report.component.ts` | `authGuard` | Time report (backend enforces manager/feature rules) |
| `/account` | `pages/account.component.ts` | `authGuard` | Preferences/password |

## 3. Guards and Client-Side Access Logic

`frontend/src/app/core/auth.guard.ts` defines functional `CanActivateFn` guards. `frontend/src/app/core/feature.service.ts` is the single client-side entitlement/methodology gateway; components should use it rather than hardcoding edition checks.

| Guard | Behavior | Evidence |
|---|---|---|
| `authGuard` | Requires `auth.loggedIn` (`mantis.token`); if no user loaded, calls `await auth.bootstrap()`; failure logs out and blocks navigation. Redirects to `/login`. | Code read; backend auth tests; verified by Playwright Chromium `auth.spec.ts` |
| `adminGuard` | Allows `auth.isAdmin()` (access level ≥ 90); otherwise redirects `/`. | Code read |
| `developerOrAdminGuard` | Allows admin or global `user.accessLevel >= 55`; otherwise redirects `/`. | Code read |
| `agileGuard` | `FeatureService.isAgile()`: requires `SCRUM_BACKLOG` entitlement and, when a project is selected, methodology not `BASIC`; otherwise redirects `/`. | Code read |
| `selectedAgileGuard` | `FeatureService.isSelectedAgileProject(projectId)`: requires selected accessible project that supports Agile under current entitlements (Scrum or Kanban depending on features); otherwise redirects `/`. | Code read |
| `scrumGuard` | `FeatureService.isScrum()`: `SCRUM_BACKLOG` entitlement + Scrum context (selected project is Scrum, or "All Projects" has at least one Scrum project); otherwise redirects `/`. | Code read |
| `kanbanGuard` | `FeatureService.isKanban()`: `KANBAN_BOARD` entitlement + Kanban context; otherwise redirects `/`. | Code read |
| `selectedProjectGuard` | Requires `auth.currentProject()`; otherwise redirects `/projects`. | Code read |
| `selectedProjectManagerGuard` | Requires selected project and admin or `myAccess >= 70` (manager); no project → `/projects`, insufficient role → `/`. | Code read; project features logic tests cover access helpers |

> Guard redirects are UX only. A user can still call APIs directly; backend `AccessService`, `EntitlementService`, `IssueService`, and dashboard/import services enforce real permissions and feature/methodology gates. A hidden route is not an authorization control.

`AuthService` (`core/auth.service.ts`) stores the JWT at `localStorage['mantis.token']` and selected project at `localStorage['mantis.project']`; bootstrap calls `/api/auth/me`, `/api/meta`, `/api/projects`, `/api/config`; exposes signals `user`, `meta`, `config`, `projects`, `projectId`; computes `isAdmin` (≥ 90), `isManager` (any project `myAccess >= 70`), project tree/options and label/option helpers. `auth.interceptor.ts` attaches `Authorization: Bearer <token>` and, on HTTP 401 except `/auth/login`, logs out so routing returns to login.

## 4. Source Map (`frontend/src/app/`)

| Directory | Contents |
|---|---|
| Core | `app.config.ts`, `app.routes.ts`, `app.component.ts`, `layout.component.ts`; `core/auth.service.ts`, `auth.guard.ts`, `auth.interceptor.ts`, `feature.service.ts`, `api.service.ts`, `models.ts`, `project-access.logic.ts`, `bulk-parse.ts`, `time.ts` |
| Pages (`pages/`) | `login`, `dashboard`, `summary`, `my-view`, `release-notes`, `issue-list`, `issue-form`, `issue-view`, `projects`, `users`, `account`, `custom-fields`, `custom-field-rules`, `project-config`, `board-config`, `bug-aging`, `import-export`, `dashboards`, `time-report`; logic modules/tests `issue-form.logic.ts`, `issue-view.logic.ts`, `project-features.logic.ts`, `custom-field.logic.ts`, `saved-filter.logic.ts` |
| Agile (`agile/`) | `agile-dashboard`, `agile-hierarchy`, `agile-list`, `agile-issue-form`, `backlog`, `sprint-list`, `sprint-dashboard`, `scrum-board`, `kanban-board`, `reports`; helpers `agile-issue-form.logic.ts`, `board.logic.ts`, `reports.logic.ts`, `scrum.logic.ts`, `agile-ui.ts` |
| Shared (`shared/`) | `filter-bar`, `bulk-bar`, `bulk-categories`, `bulk-versions`, `bulk-members`, `copy-setup`, `cf-input`, `echart`, `collapsible-panel`, `summary-tables`, `import-result`, `icon` |
| Playwright (`frontend/tests/`) | `auth.spec.ts` (login/logout shell), `responsive.spec.ts` (no horizontal overflow), `users.spec.ts` (user admin CRUD/RBAC; column indices updated for the Projects column; 5 checks intentionally skipped), `smoke.spec.ts` (new; unauthenticated redirect, backend health/correlation/OpenAPI contract, signed-in project page). Demo `example.spec.ts` removed. |

`ApiService` (`core/api.service.ts`) centralizes HTTP calls under `/api/**`, including auth/config/meta, projects/users/members/bulk setup, issues/search/export/aging, notes/attachments/monitors/relationships/history, custom fields/rules/links, tags, filters/query preview, Agile endpoints, reports, dashboards/widgets, import/export jobs, project config and API tokens. Exact backend paths are listed in [API.md](API.md).

## 5. Important UI Behaviors

- **Issue workflow:** `issue-view` shows notes/attachments/relations/history and status/assignment actions; resolved/closed issues are read-only for normal edits, with manager override paths matching backend rules. `issue-form` drives create/edit, custom field inputs, Agile fields and validation; pure mapping/validation rules live in `issue-form.logic.ts` and are tested.
- **Search/filter:** issue list/filter bar and saved filters share query/criteria models; backend visibility and advanced-filter allow-list remain authoritative. Saved-filter sharing options are constrained by project config.
- **Agile context:** `FeatureService` derives allowed project options, Scrum/Kanban/Agile contexts and methodology options from `/api/config`, `/api/meta`, `/api/projects` and the selected project. Project create/edit keeps a current methodology visible but disabled if edition no longer allows it (matches backend downgrade behavior).
- **Dashboards:** `/dashboards` uses `pages/dashboards.component.ts` for custom dashboards/templates/widgets; `/` standard dashboard uses `pages/dashboard.component.ts` and shared summary/chart components.
- **Import/export:** `/import-export` requires selected project; uses `import-result` shared component for preview/import job reports; project config/board config/bug aging pages expose Phase 11 controls.
- **Localization:** UI strings/options are primarily served from `/api/meta` labels/options and hardcoded Angular templates; there is no i18n translation framework in the frontend package/source (see [STATUS.md](STATUS.md)).

## 6. Testing and Verification Status

- `npm test` passed **78 tests** across 9 `pages/*.logic.test.ts` files (Node built-in test runner + `--experimental-strip-types`); `npm run build` passed (Bundling complete; initial bundle ~334.93 kB / 91.75 kB estimated transfer; lazy dashboard chunk ~1.09 MB). These are logic/helper tests, not Angular TestBed component tests; there are no Jasmine/Karma/Vitest component specs in `frontend/src`. Details and dates in [TESTING.md](TESTING.md).
- Playwright Chromium run (Phase 12): `npx playwright test --project=chromium` against the packaged backend jar + PostgreSQL 18.4 database (`mantis_e2e`, sample project + admin/reporter accounts) with the Angular dev server auto-started by Playwright's `webServer`: **exit 0; 40 passed, 5 skipped, 0 failed** (45 total). Coverage: login/session/logout (`auth.spec.ts`), responsive overflow at 360–1920 px (`responsive.spec.ts`), user administration/RBAC/self-protection (`users.spec.ts`; 5 unsupported-behavior checks marked skip by design), and smoke (`smoke.spec.ts`: root redirect, backend health + `X-Correlation-Id` + OpenAPI `/v3/api-docs` contains `/api/auth/login`, admin projects page).
- Phase 12 also fixed stale `users.spec.ts` column indices (Projects column precedes Status/Last Visit: status cell 5, last visit cell 6) and removed the demo `example.spec.ts`.
- Caveats: an earlier intermediate 3-browser run exposed those stale expectations and one Firefox timing flake; after the final smoke-locator fix only **Chromium** was rerun, so Firefox/WebKit final status is **not verified**. `npm start`/Angular dev server was used via Playwright `webServer`; the nginx production proxy was not browser-tested locally (Docker absent). Full UI/E2E coverage beyond auth/responsive/users/projects smoke (issues, Agile, dashboards, import/export, time report), accessibility auditing, and component tests remain `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` as detailed in [STATUS.md](STATUS.md).
