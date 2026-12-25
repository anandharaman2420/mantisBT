# Feature Inventory & Status

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [API.md](API.md) · [FRONTEND.md](FRONTEND.md) · [TESTING.md](TESTING.md) · [STATUS.md](STATUS.md)

**Snapshot:** 2026-12-25, Phase 13 Step 5 implementation in the uncommitted worktree on branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a115ec34c170e4e7f63d8b65b0b8ee4ec7d`. Status labels are defined in the [master skill](../../BUGTRACKER_AI_SKILL.md#7-status-vocabulary-and-high-level-snapshot). Clean H2 verification passed 184/184, including 4 organization-management tests. PostgreSQL and frontend/browser evidence was not rerun for Step 5. Details/caveats in [TESTING.md](TESTING.md).

## 1. Core Issue Tracking

| Capability | Backend evidence | Frontend evidence | Status |
|---|---|---|---|
| JWT login, `/auth/me`, organization switch, preferences, change password, BCrypt + legacy MD5 upgrade | `AuthController`, `PasswordService`, `JwtService`, `JwtAuthFilter`, `TenantContext`; `OrganizationAuthenticationIntegrationTest` | `login.component.ts`, `auth.service.ts`, `auth.guard.ts`, `auth.interceptor.ts` (no organization UI) | `IMPLEMENTED_AND_TESTED` for backend JWT/context/switch behavior (11 focused tests + full H2 suite); frontend organization switching is not implemented; MD5 upgrade not separately verified |
| Login brute-force throttle (per user+IP, escalating lock, address-wide/user-wide) | `LoginThrottle`, `LoginAttemptService`, config | login error handling | `IMPLEMENTED_AND_TESTED` (`LoginThrottleTest` 16 tests; in-memory only) |
| Users/admin + project assignments + protected/protected admin rules | `UserController`, `AccessService`, `ProjectMethodologyIntegrationTest` | `users.component.ts`, shared bulk members | `IMPLEMENTED_AND_TESTED` (Playwright Chromium `users.spec.ts`: list/create/update/delete/validation/deactivate-reactivate/RBAC/self-protection; 5 unsupported-behavior checks skipped by design; Firefox/WebKit not reverified) |
| Projects, categories, versions, members CRUD | `ProjectController`, `ProjectBulkController`, `ProjectBulkService` | `projects.component.ts`, bulk shared components | `IMPLEMENTED_AND_TESTED` (used throughout integration tests; bulk endpoints not directly covered → bulk row see below) |
| Project hierarchy/sub-projects + inheritance (categories/versions/custom fields/membership) | `Project.parent`, `inheritParent`, `AccessService.subtreeIds/inheritedAncestors`, `ProjectMethodologyIntegrationTest` | project tree in `auth.service.ts`, project selector | `IMPLEMENTED_AND_TESTED` |
| Issue create/edit/view/search/filter/sort/pagination | `IssueService`, `IssueController`, `FilterService` | `issue-list.component.ts`, `issue-form.component.ts`, `issue-view.component.ts`, `filter-bar.component.ts` + logic tests | `IMPLEMENTED_AND_TESTED` (backend `IssueFormIntegrationTest` 20 tests, `ApiCompatibilityIntegrationTest`; frontend issue-form/view logic tests) |
| Issue status workflow/resolution/reopen/assign/duplicate rules; resolved/closed read-only except manager | `IssueService.changeStatus`, `applyWorkflow`, `IssueFormIntegrationTest` | `issue-view.component.ts`, logic tests | `IMPLEMENTED_AND_TESTED` |
| Issue delete rules (developer+; dependent cleanup; child/epic detachment; agile delete snapshot) | `IssueService.delete`, `AgileEventService.recordIssueDeleted`, `IssueExtrasService` cleanup | issue view delete | `IMPLEMENTED_AND_TESTED` (delete via ApiCompatibility; hierarchy/epic edge behavior needs code-level care) |
| Notes (public/private, edit/delete, note types, time tracking fields) | `IssueExtrasService`, `Note`, `NoteController` routes in `IssueController` | issue view notes UI + logic | `IMPLEMENTED_AND_TESTED` (notes/private notes in ApiCompatibility; time entries see below) |
| Attachments upload/download/delete, ownership checks, size limit | `IssueExtrasService`, `Attachment`, multipart config | issue view attachments | `IMPLEMENTED_AND_TESTED` (`IssueFormIntegrationTest` upload/ownership/limits) |
| Monitors, relationships, tags, issue history view | `IssueExtrasService`, `IssueController` | issue view, tags, history | `IMPLEMENTED_AND_TESTED` (`ApiCompatibilityIntegrationTest` tags/relationships/monitors; private note visibility) |
| Issue bulk actions (max 200, per-issue transaction, partial failures) | `BulkService`, `IssueBulkController` | `bulk-bar.component.ts`, `bulk-parse.ts`, issue list | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no dedicated test class observed) |
| Move issue (ID/history preserved, category by name, handler/custom-field adjust) | `IssueService.move`, `IssueBulkController` | issue view copy/move UI (`copy-setup.component.ts`) | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no dedicated test observed) |
| Copy issue (new issue, tags/custom fields, optional notes/files/link) | `IssueService.copy`, `IssueBulkController` | issue view copy UI | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no dedicated test observed) |
| Tags CRUD/attach | `TagController`, `IssueExtrasService` | issue form/view | `IMPLEMENTED_AND_TESTED` (attach/detach in API tests; standalone tag CRUD not deeply tested) |
| News CRUD | `NewsController`, `News` | `projects.component.ts` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |
| Project bulk setup (categories/versions/members bulk, remove-members, copy-from) | `ProjectBulkService`, `ProjectBulkController`, `Dtos` bulk row/request types | `bulk-categories/versions/members`, `copy-setup` components | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no dedicated test observed; frontend has parsing/logic pieces) |
| CSV and SpreadsheetML (`.xls`) export | `ExportService`, `/api/issues/export/csv|excel` | issue list export | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` |

## 2. Custom Fields, Filters, Time, Notifications

| Capability | Evidence | Status |
|---|---|---|
| Custom field definitions (types, validation, length/regex/default/access flags) + project links + inherited links | `CustomFieldService`, `CustomFieldController`, `CustomField`, `CustomFieldProject`, `CustomFieldValue`; `IssueFormIntegrationTest` custom field paths; `AgileHierarchyIntegrationTest` custom field rule test | `IMPLEMENTED_AND_TESTED` (definition CRUD not all cases; validation/rules covered) |
| Per-issue-type custom field rules (required/visible/editable/order/edit access/default) and project custom-field config endpoint | `CustomFieldRuleService`, `CustomFieldRuleController`, `ProjectFeaturesIntegrationTest.customFieldRulesApplyPerIssueTypeAndExposeProjectConfiguration`, `AgileHierarchyIntegrationTest` | `IMPLEMENTED_AND_TESTED`; frontend `custom-field-rules.component.ts`, `custom-field.logic.ts`/test (4) |
| Saved filters (private/public, project-scoped sharing, legacy public filter isolation, validation) | `SavedFilterController`, `SavedFilter`, `SavedFilterIntegrationTest` (5), `ProjectFeaturesIntegrationTest.savedFilterSharingAndAdvancedQueryEngine` | `IMPLEMENTED_AND_TESTED`; frontend `saved-filter.logic.ts`/test (4) |
| Advanced filter/query engine (allow-listed conditions, sorting; used by saved filters/dashboards) | `FilterService`, `FilterService.search/specification/validateCriteria` | `IMPLEMENTED_AND_TESTED` (backend); dashboard widget query validation in `CustomDashboardIntegrationTest` |
| Time tracking (developer logs minutes on notes when enabled; time report for managers with CSV export) | `TimeTrackingController`, `app.time-tracking.enabled`, `IssueExtrasService` time handling, `time-report.component.ts` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no backend test class observed; frontend page exists) |
| Email notifications on issue create/update/note; recipients reporter/handler/monitors minus actor, disabled email, and users unable to see issue; async after commit, SMTP failure doesn't break request | `NotificationService`, `MailDispatcher`, `HistoryService` change collector, `MailConfig`; `MAIL_ENABLED=false` default | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no test observed; SMTP path not run) |

## 3. Agile, Scrum, Kanban (Phases 7–10)

| Capability | Evidence | Status |
|---|---|---|
| Agile issue hierarchy types (epic/story/task/bug/subtask), parent/epic validation, children/parent/hierarchy queries, `TypeParentForm`, story points, acceptance criteria | `AgileService`, `AgileController`, `IssueService` type/parent rules, `AgileHierarchyIntegrationTest` (13 tests) | `IMPLEMENTED_AND_TESTED`; frontend `agile-hierarchy.component.ts`, `agile-list.component.ts`, `agile-issue-form.component.ts` + logic test (5) |
| Product Backlog (filter/sort/reorder; Scrum projects require feature + methodology) | `BacklogService`, `BacklogController`, `SprintBacklogIntegrationTest` (4) | `IMPLEMENTED_AND_TESTED`; frontend `backlog.component.ts`, `scrum.logic.test.ts` (5) |
| Sprints CRUD, FUTURE→ACTIVE→COMPLETED lifecycle, one active sprint per project, sprint planning add/remove issues, dashboard metrics, sprint history | `SprintService`, `SprintController`, `SprintIssue`, `SprintHistory`, `SprintBacklogIntegrationTest` | `IMPLEMENTED_AND_TESTED`; frontend `sprint-list.component.ts`, `sprint-dashboard.component.ts`, `scrum.logic.test.ts` |
| Scrum board (active sprint columns/workflow/WIP statuses) and Kanban board (status workflow, optional WIP limits), legacy WIP table + per-project/user board columns configuration | `BoardService`, `BoardController`, `BoardConfigService`, `ProjectConfigController` board-config routes; `BoardIntegrationTest` (3), `KanbanEntitlementIntegrationTest` (1), `ProjectFeaturesIntegrationTest.boardColumnsCrudValidationPersonalAndLegacyWipSync` | `IMPLEMENTED_AND_TESTED`; frontend `scrum-board.component.ts`, `kanban-board.component.ts`, `board-config.component.ts`, `board.logic.ts`/test (3) |
| Agile reports: status categories, overview, burndown, velocity, sprint list/report, epics, releases, workload, sprint comparison, history; historical state reconstructed from append-only ledger (legacy history fallback) | `AgileReportService`, `AgileTimelineService`, `AgileEventService`, `AgileReportController`, `AgileReportIntegrationTest` (2), `StatusCategoryServiceTest` (3) | `IMPLEMENTED_AND_TESTED` (backend); frontend `reports.component.ts`, `reports.logic.ts`/test (8) |
| Append-only ledger idempotency/uniqueness and preservation across issue deletion/completion | `V1__phase10_agile_reports.sql`, `AgileEventType`, `AgileReportIntegrationTest.sprintsKeepTheirHistoricalScopeAndStatusAfterCompletionAndDeletion` | `IMPLEMENTED_AND_TESTED` |

## 4. Editions, Methodology & Project Controls (Phase 7.2 / Phase 11)

| Capability | Evidence | Status |
|---|---|---|
| Editions BASIC / ADVANCED / PREMIUM, feature + methodology gating, unknown edition fails fast | `Edition`, `Feature`, `EntitlementService`, `/api/config`, `EntitlementServiceTest` (5), `ProjectMethodologyIntegrationTest` (11), `SprintEntitlementIntegrationTest`, `KanbanEntitlementIntegrationTest` | `IMPLEMENTED_AND_TESTED` |
| Project methodology selection/retention (new projects default BASIC; invalid rejected; reporter cannot change; existing kept after downgrade) | `ProjectMethodologyIntegrationTest`, `ProjectController`/`ProjectConfigService` | `IMPLEMENTED_AND_TESTED` |
| Project configuration sections: `board`, `filter`, `customFields`, `bugAging`, `audit`, `dashboardDefaults`, `importExport`, `statusCategories`, `reportVisibility`; validated JSON, defaults on read, change history | `ProjectConfigService`, `ProjectConfigController`, `ProjectConfiguration`, `ProjectConfigHistory`, `ProjectFeaturesIntegrationTest.projectConfigurationDefaultsUpdateValidationHistoryAndIsolation` | `IMPLEMENTED_AND_TESTED`; frontend `project-config.component.ts`, `project-features.logic.ts`/test (14) |
| Bug aging configurable thresholds/reference/eligible types/priorities/status categories/reopened; project report with pagination/filter; single issue aging | `BugAgingService`, `ProjectConfigController`, `ProjectFeaturesIntegrationTest` bug aging + issue aging tests | `IMPLEMENTED_AND_TESTED`; frontend `bug-aging.component.ts` |
| Issue audit columns (created/updated/status/assigned/resolved/closed/reopened/fixed/sprint/comment) updated on real events; audit config selects visible columns; idempotent backfill from history | `IssueAuditService`, `AuditBackfillRunner`, `ProjectFeaturesIntegrationTest.auditColumnsReflectRealEventsAndAreBackfilledOnlyFromHistory` | `IMPLEMENTED_AND_TESTED` |
| Generic `AUTOMATION` engine | `AUTOMATION` exists only as a PREMIUM `Feature`/`Edition` flag; no automation engine/service/UI found. | `NOT_IMPLEMENTED` (entitlement flag itself is `IMPLEMENTED_AND_TESTED` via `EntitlementServiceTest`) |

## 5. Dashboards, Import/Export, Overview/Reports

| Capability | Evidence | Status |
|---|---|---|
| Custom dashboards CRUD, duplication, default flag, sharing, layout, personal visibility, templates, widget CRUD/data, query preview, widget catalog; Agile project requirement | `DashboardService`, `DashboardController`, `CustomDashboardIntegrationTest` (4) | `IMPLEMENTED_AND_TESTED` (backend); frontend `dashboards.component.ts` + `dashboard.component.ts` (standard dashboard); dashboard E2E/responsive not run |
| Widget catalog items (open by status/priority, assignee, story points, bug aging, created/resolved trend, KPI total/open, issue table, sprint/epic issues) and query visualizations | `DashboardService.catalog`, `DashboardService.widgetData/preview` | `IMPLEMENTED_AND_TESTED` (catalog/widget data in CustomDashboardIntegrationTest) |
| XLSX import/export with templates; agile/basic sheet sets; preview/execute; import job tracking; error workbook; checksum rejection if file changes after preview; validation errors | `ExcelImportExportService`, `ExcelWorkbookService`, `ImportExportController`, `ImportJob`; `ImportExportIntegrationTest` (4), `ProjectFeaturesIntegrationTest.importExecutionRejectsWorkbookChangedAfterPreview` | `IMPLEMENTED_AND_TESTED` (backend); frontend `import-export.component.ts`, shared import result |
| My View landing boxes (assigned, reported, resolved/waiting verification, monitored, unassigned, modified 7d), visibility-aware | `MyViewService`, `OverviewController`, `OverviewIntegrationTest` (9) | `IMPLEMENTED_AND_TESTED`; frontend `my-view.component.ts` |
| Roadmap and Changelog by version (unreleased/not obsolete with target version; resolved/closed by fixed-in version; project scope incl. sub-projects; cap 5000 with truncated flag) | `ReleaseNotes`, `ReleaseNotesService`, `OverviewController`, `OverviewIntegrationTest`, `ReleaseNotesTest` (8) | `IMPLEMENTED_AND_TESTED`; frontend `release-notes.component.ts` |
| Summary report (totals, by status/severity/priority/resolution/category/project/developer/reporter; opened vs resolved windows 1..365 days; open-by-age buckets; longest open; most active) and `/api/summary` dashboard summary | `SummaryReport`, `SummaryService`, `SummaryIntegrationTest` (8), `SummaryReportTest` (7) | `IMPLEMENTED_AND_TESTED`; frontend `summary.component.ts`, `dashboard.component.ts`, `summary-tables.component.ts` |
| Status categories service (default classic mapping, overrides, unknown→TO_DO) | `StatusCategoryService`, `StatusCategoryServiceTest` | `IMPLEMENTED_AND_TESTED` |

## 6. API Layer & Operations

| Capability | Evidence | Status |
|---|---|---|
| Mantis-compatible REST under `/api/rest/**` (issues search/get/create/patch/delete, notes, files, relationships, tags, monitors; projects/categories/versions/issues; users me/get) | `RestIssueController`, `RestProjectController`, `RestUserController`, `RestMapper`, `RestExceptionHandler`; `ApiCompatibilityIntegrationTest` (23 tests covering core REST + SOAP) | `IMPLEMENTED_AND_TESTED` for tested endpoints; full MantisBT parity `PARTIALLY_IMPLEMENTED` |
| MantisConnect-style SOAP at `/api/soap` with credentials, supported subset (`mc_version`, `mc_login`, `mc_projects_get_user_accessible`, `mc_project_get_issues`, `mc_issue_get/add/update/delete`, `mc_issue_notes_get`, `mc_issue_note_add`), unsupported operations → fault; WSDL served | `SoapController`, `SoapAuthService`, `SoapMapper`, `SoapXml`, `mantisconnect.wsdl`; ApiCompatibility SOAP tests | `PARTIALLY_IMPLEMENTED` (subset of MantisConnect; supported operations tested) |
| API tokens (create/list/revoke, raw shown once, hash stored, organization-scoped auth via Authorization header, disabled switch) | `ApiTokenService`, `ApiTokenController`, `ApiToken`, `JwtAuthFilter`, `OrganizationAuthenticationIntegrationTest`; `ApiCompatibilityIntegrationTest`, `ApiDisabledIntegrationTest` | `IMPLEMENTED_AND_TESTED` on H2; validates active organization membership per use |
| API feature switches REST/SOAP/token disabled → 404 / token rejected | `ApiProperties`, `@ConditionalOnProperty`, `ApiDisabledIntegrationTest` (3) | `IMPLEMENTED_AND_TESTED` |
| API rate limit (per-instance sliding window on `/api/rest`, `/api/soap`, 120 rpm default, 429) | `ApiRequestFilter`, `ApiRateLimitIntegrationTest` (1) | `IMPLEMENTED_AND_TESTED` (in-memory/single instance) |
| API request logging (method/path/status/duration; no bodies/credentials) | `ApiRequestFilter`, `API_LOGGING_ENABLED=false` default | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no test observed) |
| Health/Actuator, OpenAPI/Swagger, prod profile with strict secrets/validate, correlation id | `application-prod.yml`, `StartupSecurityValidator`, `CorrelationIdFilter`, `OpenApiConfig`, `SecurityConfig`, Actuator + springdoc 2.6.0 in `pom.xml`; `StartupSecurityValidatorTest` (4), `CorrelationIdFilterTest` (2), `PostgresIntegrationIT`, live prod startup/restart on PostgreSQL 18.4 | `IMPLEMENTED_AND_TESTED` (health/info/metrics auth boundary, OpenAPI 3.0.1 148 paths, correlation header, fail-closed secrets, admin password not reset; `/actuator/info` body and Swagger UI render not individually asserted; PG16/JDK17 CI not executed) |
| Error hardening (generic 500, 413 upload, prod error detail hidden) | `ApiExceptionHandler`, `application-prod.yml`, `pom.xml` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (code/config inspected, compiles and existing error tests pass; no dedicated live assertion of generic 500 body/413) |
| Correlation/observability for browser E2E | `smoke.spec.ts`, `PostgresIntegrationIT`, live prod check | `IMPLEMENTED_AND_TESTED` (Chromium `smoke.spec.ts` asserts health + `X-Correlation-Id` + OpenAPI contract contains `/api/auth/login`; admin projects page smoke) |

## 7. Frontend Feature Surface

| Area | Pages/Components | Status |
|---|---|---|
| Auth/Login/Account | `login.component.ts`, `account.component.ts`, `auth.service.ts`, guards/interceptor | `IMPLEMENTED_AND_TESTED` for login/session/logout (Playwright Chromium `auth.spec.ts`) + build; account preferences/change-password UI not browser-tested → overall partially verified |
| Issue list/form/view/search/filter/export/bulk/copy/move | `issue-list`, `issue-form`, `issue-view`, shared `filter-bar`, `bulk-*`, `copy-setup`, `cf-input` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (logic tests 32+3 + build; no issue E2E) |
| Dashboard/Summary/My View/Roadmap/Changelog | `dashboard.component`, `summary.component`, `my-view.component`, `release-notes.component`, `summary-tables`, `echart` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (logic tests + build; no E2E) |
| Projects/users/custom fields/rules/config/board config/bug aging/time report | corresponding `pages/*.component.ts` + shared bulk components | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` overall (Playwright Chromium covers user admin flows and admin projects-page smoke + responsive overflow; project-features logic 14, custom-field logic 4; broader pages not E2E-tested) |
| Agile workspace | `agile/*` components + logic helpers (`agile-issue-form`, `board`, `reports`, `scrum`, `agile-ui`) | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (logic tests: agile-issue-form 5, board 3, reports 8, scrum 5; full UI E2E not run) |
| Dashboards page | `dashboards.component.ts` (custom dashboards) | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no frontend logic test; backend tested) |
| Import/export page | `import-export.component.ts`, `import-result.component.ts` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (backend tested; no frontend logic test) |
| Time report | `time-report.component.ts` | `IMPLEMENTED_BUT_NOT_FULLY_VERIFIED` (no backend/frontend tests observed) |
| Playwright browser regression (`frontend/tests/`) | `auth`, `responsive`, `users`, `smoke` specs; `playwright.config.ts` with `webServer` | `IMPLEMENTED_AND_TESTED` for Chromium (40 passed, 5 intentionally skipped, 0 failed; real backend jar + PostgreSQL 18.4 + Angular dev server); Firefox/WebKit not rerun after final fix; nginx production runtime not browser-tested |

## 8. Permission & Workflow Matrix (Verified Rules)

Access level values: viewer 10, reporter 25, updater 40, developer 55, manager 70, administrator 90.

| Action | Minimum / rule |
|---|---|
| View project/issue list/dashboard/reports | active organization member plus viewer/project role; OWNER/ADMIN get project access only in their active organization; cross-organization project/issue lookups on selected paths → 404; platform admin has no implicit tenant data access |
| Create issue / copy issue into target project | reporter in project; create validates project, summary, description, category belongs/usable, handler can handle, enums valid, agile type allowed by methodology/edition; reporter cannot assign on create (test) |
| Update issue | updater in project (normal edit); resolved/closed issues read-only except manager; updater cannot touch developer-only fields (test); reporter cannot update |
| Change status/resolution/reopen | developer in project; workflow/assignment rules in `IssueService.applyWorkflow`; manager can override readonly; reporter cannot |
| Delete issue | developer in project (per code/docs) |
| Move issue | developer in source project + reporter in target project |
| Add note/attachment/monitor/relation/tag | typically reporter/updater+ with visibility checks; notes/attachments on invisible issue denied; private note hidden appropriately |
| Log time on note | developer (when time tracking enabled) |
| Time report | manager per project |
| Project settings/categories/versions/members/board config/custom field links | manager in project (some admin-only actions e.g., project create/delete/parent? per code); project manager cannot grant admin or modify higher-role members; admin manages users/custom field definitions |
| Custom dashboards | project must be Agile methodology; owner/edit/share rules; shared access level; default one per scope rules (tests) |
| Excel import/export | manager/admin-style project role checks (source/test: templates/import/export permissions tested; basic vs agile sheets enforced) |
| Agile issue creation | viewer cannot; reporter cannot update; anonymous cannot read; edition + methodology gates |
| API tokens | JWT session in active organization can create/list own tokens; organization admin can revoke tokens in that organization; enabled user and current membership required for token use |
| Active organization context | JWT tenant claim or single-active-membership compatibility is server-validated; switching requires active membership; client organization headers are ignored; missing tenant context is denied |
| Tenant project/issue boundary (Step 3 selected paths) | OWNER/ADMIN project authority applies only within active organization; MEMBER follows project roles/inheritance; platform admin is separate and has no implicit tenant data access; selected cross-tenant project/issue lookups return 404 |
| Remaining module tenant checks (Step 4, partial) | Agile enumeration/backlog references, dashboard share/copy, import/export filter/user/custom-field resolution, project bulk setup, bulk category selection and notification change labels validate tenant ownership in selected paths; dashboard positive/negative isolation case is tested; broader module-specific security coverage remains pending |
| Organization APIs and membership (Step 5) | Tenant-scoped organization list/detail/create/update and member management; OWNER/ADMIN hierarchy and last-owner guard; platform-admin JWT endpoints expose organization metadata only; JWT-only REST selection and validated SOAP organization header; no Angular organization UI |

> Where a cell says "per code/docs" without a named test, treat it as `IMPLEMENTED` not `IMPLEMENTED_AND_TESTED`. For exact exceptions inspect `AccessService`, `IssueService`, `IssueExtrasService`, and the named integration tests.

## 9. Edition / Methodology Matrix (from `Edition.java`)

| Edition | Features | Allowed methodologies |
|---|---|---|
| `BASIC` | `ISSUE_TRACKING` | basic (10) |
| `ADVANCED` | `+ SCRUM_BACKLOG` | basic (10), scrum (20) |
| `PREMIUM` | `+ KANBAN_BOARD, ADVANCED_REPORTS, WORKFLOW_CUSTOMIZATION, AUTOMATION` | basic (10), scrum (20), kanban (30) |

- New projects default to BASIC methodology; BASIC projects reject Agile work item types/backlog/sprints/boards and basic workbook templates exclude Agile sheets (tests).
- Scrum backlog/sprint endpoints require `SCRUM_BACKLOG` feature + Scrum methodology; Kanban board requires `KANBAN_BOARD` feature + Kanban methodology.
- Project workflow/board config/custom field rules/aging/audit/dashboards are under Phase 11 project controls; dashboards require an Agile project; report/config gating is tested in `ProjectFeaturesIntegrationTest`/`CustomDashboardIntegrationTest`.
- `AUTOMATION` is only an entitlement member in current source; no automation execution feature found.
