# API Inventory

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [ARCHITECTURE.md](ARCHITECTURE.md) · [FEATURES.md](FEATURES.md) · [FRONTEND.md](FRONTEND.md)

**Snapshot:** 2026-12-25, Phase 13 Step 5 implementation in the uncommitted worktree on branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a115ec34c170e4e7f63d8b65b0b8ee4ec7d`. Steps 4–5 add selected tenant ownership checks and organization/member/platform endpoints. Source of truth for payload shapes: `backend/src/main/java/com/mantis/dto/Dtos.java` (web API) and `backend/src/main/java/com/mantis/api/rest/RestDtos.java` (Mantis REST). Endpoint paths/methods below were extracted from controller annotations; query parameters are summarized rather than exhaustively enumerated. Live OpenAPI contract at `GET /v3/api-docs` (historical Phase 12 verification: OpenAPI 3.0.1, 148 paths).

## 1. Conventions

| Aspect | Web API (`/api/**` except `/api/rest`, `/api/soap`) | Mantis REST (`/api/rest/**`) | SOAP (`/api/soap`) |
|---|---|---|---|
| Auth | `Authorization: Bearer <jwt>`; API tokens accepted when token auth enabled; tenant endpoints require a validated active organization | JWT or organization-scoped API token (`Bearer <jwt/raw-token>`; raw token also accepted without Bearer) | Username/password in SOAP body per MantisConnect; optional membership-validated `X-Organization-Id`, with safe single-active-org fallback |
| Content | JSON (`application/json`), multipart for uploads; blob downloads | JSON snake_case; multipart upload | SOAP 1.1 XML |
| Errors | `{"message":"..."}` (ApiExceptionHandler); validation joins `field: message`; integrity 409 generic; unexpected errors log server-side and return generic `500`; oversized upload returns `413` with safe message; production hides error details | `{"code":<status>,"message":"..."}` (RestExceptionHandler scoped to `com.mantis.api.rest`) | SOAP Fault (`SoapFault`) |
| Unauthenticated | HTTP 401 (`HttpStatusEntryPoint`) | HTTP 401 | SOAP fault / auth failure |
| Correlation | `X-Correlation-Id` accepted (1–64 `[A-Za-z0-9._-]`) or generated; echoed in every response and included in server logs via MDC | Same | Same |
| Disable switches | Always exposed unless auth required | `API_REST_ENABLED=false` → controllers not registered (404) | `API_SOAP_ENABLED=false` → not registered (404) |
| Rate limit | n/a (filter only covers rest/soap) | Per-instance sliding window (`API_RATE_LIMIT_ENABLED`, default 120 rpm), 429 JSON `{code:429,message:"Too many requests"}` | Same `ApiRequestFilter` limit applies |
| Pagination | `PageResult<T>` `{items,total,page,size}` (page 0-based in backend calls; confirm controller defaults) | `IssueListDto` `{issues,totalCount,page,pageSize}` | MantisConnect-shaped results |

**Bulk result:** `BulkResult {succeeded:int, failures:[{issueId,message}]}` (`POST /api/issues/bulk`, max 200 IDs).
**Import/export:** `ImportResult {created,updated,skipped,removed,problems:[RowMessage]}` for project bulk setup; Excel import returns `ImportResultView {job, report}` (`ImportJobView`, `ImportReport`), and preview/execute multipart part name `file` with optional `mode`; export routes return workbook/blob bytes. Error report job endpoint returns a downloadable workbook.
**Important:** `POST /api/issues/{id}/monitors` body optional `{userId}`; `DELETE /api/issues/{id}/monitors` takes optional `?userId=` query parameter (own monitor/unmonitor semantics).

## 2. Auth, Config, Meta, Tokens

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/auth/login` | Public login; `{username,password}` → `{token, user}`; throttled |
| GET | `/api/auth/me` | Current user view, active organization (if selected) and enabled memberships |
| POST | `/api/auth/switch-organization` | JWT session only; `{organizationId}` → new `{token, organization, role}` after current active membership validation |
| GET | `/api/organizations` | List the caller's enabled active organization memberships (id, name, slug, role) |
| GET | `/api/organizations/{organizationId}` | Organization metadata for an active member; other organizations return 404 |
| POST | `/api/organizations` | JWT only; `{name,slug?}` creates an organization and OWNER membership, returning a tenant JWT for the new organization |
| PUT | `/api/organizations/{organizationId}` | Selected organization OWNER/ADMIN updates its name; slug is immutable |
| GET | `/api/organizations/{organizationId}/members` | Selected organization OWNER/ADMIN lists minimal member identity/role/status fields |
| POST | `/api/organizations/{organizationId}/members` | OWNER/ADMIN adds an existing user `{userId,role}`; ADMIN may grant MEMBER only; duplicate memberships return 409 |
| PUT | `/api/organizations/{organizationId}/members/{memberId}/role` | OWNER/ADMIN role change under owner/admin hierarchy and last-active-OWNER protection |
| PATCH | `/api/organizations/{organizationId}/members/{memberId}/active` | OWNER/ADMIN activate/deactivate; last active OWNER cannot be deactivated |
| DELETE | `/api/organizations/{organizationId}/members/{memberId}` | OWNER/ADMIN remove member; last active OWNER cannot be removed |
| GET | `/api/platform/organizations` | Platform-admin JWT only; lists organization metadata, without tenant project data |
| GET | `/api/platform/organizations/{organizationId}` | Platform-admin JWT only; inspect organization metadata/status |
| PATCH | `/api/platform/organizations/{organizationId}/enabled` | Platform-admin JWT only; `{enabled}` changes organization availability, not project-data access |
| PUT | `/api/auth/preferences` | Update `emailEnabled` preference |
| POST | `/api/auth/change-password` | Current + new password; throttled; min new length 6 |
| GET | `/api/config` | Feature switches: `timeTracking`, `edition`, `features`, `methodologies` |
| GET | `/api/meta` | Enum labels/options for frontend (`Lookups`) and edition/methodology info |
| GET | `/api/tokens` | List current user's API tokens (never secret/raw token) |
| POST | `/api/tokens` | Create token `{name}` (201); response includes raw `token` once + `details` |
| DELETE | `/api/tokens/{id}` | Revoke token (owner or admin; 204) |

API token config: `app.api.token.enabled` (`API_TOKEN_ENABLED=true`). Tokens are stored as SHA-256 hashes and scoped to their persisted organization. Every use requires an enabled token/user/organization and a currently active membership in that organization. Creation, listing, and revocation require a JWT with active organization context; API-token credentials cannot create tokens. Tokens cannot switch or access another organization.

JWTs continue to identify the global username and may include `organizationId`. The server validates that claim against the user's current active membership and enabled organization on every request. Legacy claimless JWTs resolve context only when there is exactly one active membership; multi-organization and no-membership sessions stay authenticated but cannot use tenant-scoped endpoints until switching to a valid organization. REST ignores `X-Organization-Id`; JWT switching remains the only REST tenant selector. API tokens remain pinned to their persisted organization and cannot use JWT-only switching or platform administration. Organization create/update/member APIs enforce membership and OWNER/ADMIN hierarchy. Platform organization operations require an explicit platform-admin JWT and expose metadata only, never tenant project data.

## 3. Projects, Configuration, Bulk Setup

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/projects` | Projects visible to current user (with `myAccess`) |
| GET | `/api/projects/{id}` | One project (visibility/access checked) |
| POST | `/api/projects` | Create project (admin-level per service rules) |
| PUT | `/api/projects/{id}` | Update project (name/status/enabled/viewState/description/parent/inheritParent/methodology rules) |
| DELETE | `/api/projects/{id}` | Delete project (rejected if sub-projects exist) |
| GET | `/api/projects/{id}/categories` | Categories including inherited ones (marked inherited) |
| POST | `/api/projects/{id}/categories` | Add category |
| PUT | `/api/projects/categories/{cid}` | Update category |
| DELETE | `/api/projects/categories/{cid}` | Delete category |
| GET | `/api/projects/{id}/versions` | Versions including inherited |
| POST | `/api/projects/{id}/versions` | Add version |
| PUT | `/api/projects/versions/{vid}` | Update version |
| DELETE | `/api/projects/versions/{vid}` | Delete version |
| GET | `/api/projects/{id}/members` | Explicit project members |
| PUT | `/api/projects/{id}/members` | Add/update member `{userId,accessLevel}` |
| DELETE | `/api/projects/{id}/members/{userId}` | Remove member |
| POST | `/api/projects/{pid}/categories/bulk` | Bulk categories `{rows:[{name,assignee}]}` (max 5000) |
| POST | `/api/projects/{pid}/versions/bulk` | Bulk versions `{rows:[{version,description,released,obsolete}]}` (max 2000) |
| POST | `/api/projects/{pid}/members/bulk` | Bulk onboard/update members `{rows:[{user,accessLevel,email,realname}], defaultLevel,...}` (max 2000) |
| POST | `/api/projects/{pid}/members/remove-bulk` | Remove members by userIds (max 2000) |
| POST | `/api/projects/{pid}/copy-from` | Copy categories/versions/members/custom fields from another project |
| GET | `/api/projects/{projectId}/config` | All project config sections (defaults generated if absent) |
| GET | `/api/projects/{projectId}/config/history` | Project config change history |
| GET | `/api/projects/{projectId}/config/{section}` | One section; valid: `board`, `filter`, `customFields`, `bugAging`, `audit`, `dashboardDefaults`, `importExport`, `statusCategories`, `reportVisibility` |
| PUT | `/api/projects/{projectId}/config/{section}` | Update/validate section (`{config:...}` / map body; writes history) |
| GET | `/api/projects/{projectId}/board-config` | Effective board columns (`boardType` optional, `personal` bool) |
| PUT | `/api/projects/{projectId}/board-config` | Update shared/personal board columns (`BoardConfigForm`) |
| GET | `/api/projects/{projectId}/bug-aging/config` | Project bug aging config |
| PUT | `/api/projects/{projectId}/bug-aging/config` | Update bug aging config (validated, history) |
| GET | `/api/projects/{projectId}/bug-aging/report` | Paginated bug aging report (`level`, `issueType`, `assignee`, `page`, `size`) |

## 4. Issues, Notes, Attachments, Related Data

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/issues` | Search/filter/sort/page visible issues; query params include project/status/handler/reporter/priority/severity/category/hideClosed/text/sort/page/size (see controller/`Filter`) |
| GET | `/api/issues/export/csv` | CSV export of current filter |
| GET | `/api/issues/export/excel` | Excel SpreadsheetML export of current filter |
| GET | `/api/issues/{id}` | Issue view (404 if invisible) |
| GET | `/api/issues/{id}/aging` | Issue aging evaluation using project config |
| POST | `/api/issues` | Create issue (validated; reporter+; issue type methodology/edition checks) |
| PUT | `/api/issues/{id}` | Update issue (partial field updates per submitted fields; updater+; resolved/closed restricted) |
| POST | `/api/issues/{id}/status` | Change status/resolution/handler/duplicate (developer+; workflow rules) |
| DELETE | `/api/issues/{id}` | Delete issue and dependent rows (developer+; agile delete snapshot) |
| GET | `/api/summary` | Dashboard summary counts/filter by optional `projectId` |
| GET | `/api/issues/{id}/history` | History entries with readable labels |
| GET | `/api/issues/{id}/notes` | Visible notes (public/private filtering) |
| POST | `/api/issues/{id}/notes` | Add note (text/private/type/time minutes) |
| PUT | `/api/notes/{noteId}` | Update note (permission/ownership) |
| DELETE | `/api/notes/{noteId}` | Delete note |
| GET | `/api/issues/{id}/attachments` | List attachments metadata |
| POST | `/api/issues/{id}/attachments` | Upload multipart file (`file`), limit enforced |
| GET | `/api/attachments/{attId}` | Download attachment bytes with headers |
| DELETE | `/api/attachments/{attId}` | Delete attachment (ownership/permission) |
| POST | `/api/issues/{id}/monitors` | Monitor issue (optional body userId; permissions rules) |
| DELETE | `/api/issues/{id}/monitors` | Unmonitor (optional `?userId`) |
| GET | `/api/issues/{id}/relationships` | List relationships |
| POST | `/api/issues/{id}/relationships` | Add relationship `{type,otherIssueId}` |
| DELETE | `/api/relationships/{relId}` | Delete relationship |
| GET | `/api/issues/{issueId}/audit` | Issue audit timestamps/users view (configured/available columns) |
| POST | `/api/issues/bulk` | Bulk action on up to 200 issues (`ids`, `action`, `intValue` etc.); per-issue transactions |
| POST | `/api/issues/{id}/move` | Move issue to target project `{projectId}` (developer source + reporter target) |
| POST | `/api/issues/{id}/copy` | Copy issue (`CopyForm`: target project, copy notes/files, link to original) |

Other web resources:

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/tags` | List tags |
| POST | `/api/tags` | Create tag |
| DELETE | `/api/tags/{id}` | Delete tag |
| GET | `/api/news` | News list (optional `projectId`) |
| POST | `/api/news` | Create news |
| DELETE | `/api/news/{id}` | Delete news |
| GET | `/api/time-tracking` | Time report for managers (project/period filters; feature toggle) |
| GET | `/api/filters` | Own saved filters + project-shared public filters visible to user (optional `projectId`) |
| POST | `/api/filters` | Create saved filter (criteria validated; public only with project + config allow) |
| PUT | `/api/filters/{id}` | Update own filter |
| DELETE | `/api/filters/{id}` | Delete own filter |
| POST | `/api/filters/execute` (alias `/api/filters/search`) | Execute advanced `FilterCriteria` with visibility rules; paginated |
| GET | `/api/my-view` | My View boxes (optional `projectId`) |
| GET | `/api/roadmap` | Roadmap blocks (optional `projectId`) |
| GET | `/api/changelog` | Changelog blocks (optional `projectId`) |
| GET | `/api/reports/summary` | Summary report (optional `projectId`) |

## 5. Custom Fields, Rules, Agile, Boards, Reports

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/custom-fields` | List field definitions |
| POST | `/api/custom-fields` | Create definition |
| PUT | `/api/custom-fields/{id}` | Update definition |
| DELETE | `/api/custom-fields/{id}` | Delete definition |
| GET | `/api/projects/{pid}/custom-field-links` | Effective linked fields (own + inherited) |
| GET | `/api/projects/{pid}/custom-field-links/available` | Available fields to link |
| PUT | `/api/projects/{pid}/custom-field-links` | Link field `{fieldId,sequence}` |
| DELETE | `/api/projects/{pid}/custom-field-links/{fieldId}` | Unlink field |
| GET | `/api/projects/{pid}/custom-fields` | Fields applicable to project/report form (`issueType` optional) |
| GET | `/api/custom-fields/{fieldId}/rules` | Per-issue-type rules for field |
| PUT | `/api/custom-fields/{fieldId}/rules` | Replace rules (unique issueType; issueType 0 fallback) |
| DELETE | `/api/custom-fields/{fieldId}/rules/{ruleId}` | Delete one rule |
| GET | `/api/projects/{projectId}/custom-field-config` | Project custom field configuration view (rules, inherited/effective) |
| POST | `/api/agile/epics` | Create epic |
| POST | `/api/agile/stories` | Create user story |
| POST | `/api/agile/tasks` | Create task |
| POST | `/api/agile/subtasks` | Create subtask |
| GET | `/api/agile/epics` | List visible epics (optional `projectId`) |
| GET | `/api/agile/stories` | List user stories |
| GET | `/api/agile/tasks` | List tasks |
| GET | `/api/agile/subtasks` | List subtasks |
| GET | `/api/agile/issues/{id}/children` | Visible children of issue |
| GET | `/api/agile/issues/{id}/parent` | Parent issue info or null |
| GET | `/api/agile/epics/{id}/hierarchy` | Epic hierarchy tree (only visible issues) |
| PUT | `/api/agile/issues/{id}/hierarchy` | Set issue type/parent/epic (`TypeParentForm`) |
| PATCH | `/api/agile/issues/{id}/story-points` | Update story points |
| PATCH | `/api/agile/issues/{id}/acceptance-criteria` | Update acceptance criteria |
| GET | `/api/projects/{projectId}/backlog` | Scrum backlog filtered/sorted (feature+methodology gates) |
| PUT | `/api/projects/{projectId}/backlog/reorder` | Reorder backlog (`issueIds` order) |
| GET | `/api/projects/{projectId}/sprints` | List project sprints (optional status filter) |
| POST | `/api/projects/{projectId}/sprints` | Create sprint |
| GET | `/api/sprints/{sprintId}` | Sprint dashboard |
| PUT | `/api/sprints/{sprintId}` | Update sprint |
| DELETE | `/api/sprints/{sprintId}` | Delete sprint |
| POST | `/api/sprints/{sprintId}/start` | Start sprint (FUTURE→ACTIVE; one active/project) |
| POST | `/api/sprints/{sprintId}/complete` | Complete sprint (`unfinishedAction`/`targetSprintId`) |
| POST | `/api/sprints/{sprintId}/issues` | Add issues to sprint (`issueIds`/`issueId`) |
| DELETE | `/api/sprints/{sprintId}/issues/{issueId}` | Remove issue from sprint |
| GET | `/api/projects/{projectId}/scrum-board` | Active-sprint Scrum board (filters optional issueType/handler etc.) |
| GET | `/api/projects/{projectId}/kanban-board` | Kanban status board (filters optional) |
| PUT | `/api/projects/{projectId}/kanban-board/wip-limits` | Update WIP limits (`limits:[{status,wipLimit}]`) |
| GET | `/api/projects/{projectId}/reports/status-categories` | Status→category mapping entries |
| GET | `/api/projects/{projectId}/reports/overview` | Reports overview |
| GET | `/api/projects/{projectId}/reports/burndown` | Burndown (sprint params) |
| GET | `/api/projects/{projectId}/reports/velocity` | Velocity (count params) |
| GET | `/api/projects/{projectId}/reports/sprints` | Sprint list for report selectors |
| GET | `/api/projects/{projectId}/reports/sprints/{sprintId}` | Single sprint report |
| GET | `/api/projects/{projectId}/reports/epics` | Epic progress |
| GET | `/api/projects/{projectId}/reports/releases` | Release progress |
| GET | `/api/projects/{projectId}/reports/workload` | Developer workload (`from`/`to` dates) |
| GET | `/api/projects/{projectId}/reports/sprint-comparison` | Sprint comparison (sprint ids) |
| GET | `/api/projects/{projectId}/reports/history` | Agile history range (`from`/`to` dates) |

## 6. Dashboards, Import/Export

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/projects/{projectId}/dashboards` | List dashboards visible to user in project |
| POST | `/api/projects/{projectId}/dashboards` | Create dashboard (private default; agile project required) |
| GET | `/api/dashboards/{id}` | Dashboard detail (permission checked) |
| PUT | `/api/dashboards/{id}` | Update dashboard |
| DELETE | `/api/dashboards/{id}` | Delete dashboard |
| POST | `/api/dashboards/{id}/duplicate` | Duplicate dashboard (optional target project) |
| PUT | `/api/dashboards/{id}/default` | Set/unset default dashboard |
| PUT | `/api/dashboards/{id}/shares` | Replace dashboard shares (`shares:[{userId,accessLevel,canEdit}]`) |
| PUT | `/api/dashboards/{id}/layout` | Update widget layout (`items:[{widgetId,position,width,height}]`) |
| GET | `/api/projects/{projectId}/dashboard-templates` | Dashboard templates |
| GET | `/api/dashboards/{id}/widgets` | List widgets |
| POST | `/api/dashboards/{id}/widgets` | Create widget (`WidgetForm`) |
| PUT | `/api/widgets/{widgetId}` | Update widget |
| DELETE | `/api/widgets/{widgetId}` | Delete widget |
| GET | `/api/widgets/{widgetId}/data` | Evaluate widget (GET convenience) |
| POST | `/api/widgets/{widgetId}/data` | Evaluate widget with request overrides |
| GET | `/api/dashboards/{id}/widgets/{widgetId}/data` | Evaluate dashboard widget (nested path) |
| POST | `/api/dashboards/{id}/widgets/{widgetId}/data` | Evaluate dashboard widget with request |
| GET | `/api/widgets/catalog` | Widget catalog definitions |
| POST | `/api/projects/{projectId}/query/preview` | Preview query/grouping/metric over visible issues |
| GET | `/api/projects/{projectId}/import/template` | XLSX import template (`sample` optional; agile vs basic per methodology) |
| GET | `/api/projects/{projectId}/export/template` | Alias of import template |
| GET | `/api/projects/{projectId}/export/excel` | XLSX project export (`scope`, `filterId`, `sprintId`, `epicId`, etc.) |
| GET | `/api/projects/{projectId}/export` | Export alias |
| GET | `/api/projects/{projectId}/export/filter/{filterId}` | Export using saved filter (`includeAudit` optional) |
| POST | `/api/projects/{projectId}/import/preview` | Multipart preview/validate workbook (`file`, optional `mode`); returns job+report |
| POST | `/api/projects/{projectId}/import/execute` | Multipart execute import (checksum must match preview / idempotency; optional `mode`, idempotency params) |
| GET | `/api/projects/{projectId}/import/jobs` | Import job list |
| GET | `/api/projects/{projectId}/import/jobs/{jobId}` | Import job detail |
| GET | `/api/projects/{projectId}/import/jobs/{jobId}/errors` | Download error/warning workbook |

## 7. Mantis-Compatible REST (`/api/rest`)

Conditional on `app.api.rest.enabled` (`API_REST_ENABLED`). JSON field names are snake_case per `RestDtos.java`; enum inputs accept numeric id or name (tests). Paths verified:

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/rest/users/me` | Current user |
| GET | `/api/rest/users/{id}` | User by id |
| GET | `/api/rest/projects` | Accessible projects |
| GET | `/api/rest/projects/{id}` | Project detail |
| GET | `/api/rest/projects/{id}/categories` | Project categories |
| GET | `/api/rest/projects/{id}/versions` | Project versions |
| GET | `/api/rest/projects/{id}/issues` | Issues for project (paginated) |
| GET | `/api/rest/issues` | Search issues (project_id, pagination/sort/search params) |
| GET | `/api/rest/issues/{id}` | Get issue |
| POST | `/api/rest/issues` | Create issue |
| PATCH | `/api/rest/issues/{id}` | Update issue |
| DELETE | `/api/rest/issues/{id}` | Delete issue |
| GET | `/api/rest/issues/{id}/notes` | Notes |
| POST | `/api/rest/issues/{id}/notes` | Add note |
| GET | `/api/rest/issues/{id}/files` | Attachment list |
| POST | `/api/rest/issues/{id}/files` | Upload file (multipart) |
| GET | `/api/rest/issues/{id}/files/{fileId}` | Download file |
| GET | `/api/rest/issues/{id}/relationships` | Relationships |
| POST | `/api/rest/issues/{id}/relationships` | Add relationship |
| DELETE | `/api/rest/issues/{id}/relationships/{relationshipId}` | Delete relationship |
| GET | `/api/rest/issues/{id}/tags` | Issue tags |
| POST | `/api/rest/issues/{id}/tags` | Attach/create tag (`TagInputDto`) |
| DELETE | `/api/rest/issues/{id}/tags/{tagId}` | Detach tag |
| GET | `/api/rest/issues/{id}/monitors` | Monitors |
| POST | `/api/rest/issues/{id}/monitors` | Add monitor |
| DELETE | `/api/rest/issues/{id}/monitors/{userId}` | Remove monitor |

All operations reuse `IssueService`, `IssueExtrasService`, `AccessService`, etc., so visibility/workflow/history/notifications match the web UI. Existing `docs/API_COMPATIBILITY.md` contains examples, compatibility matrix, and Postman details; its test counts/schema guidance were updated in Phase 12 and REST/SOAP scope remains a subset.

## 8. SOAP (MantisConnect-style)

Authenticated SOAP operations accept an optional HTTP `X-Organization-Id` header. When supplied, the organization must be enabled and the body-authenticated user must have active membership. Without the header, legacy single-active-organization resolution remains available; multi-organization users must select explicitly. The header cannot grant project access: project and issue operations continue through tenant-aware `AccessService`/`IssueService` checks. REST does not use this header.

Conditional on `app.api.soap.enabled` (`API_SOAP_ENABLED`).

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/soap` | SOAP 1.1 endpoint; operations dispatched by XML body, username/password supplied per MantisConnect operation |
| GET | `/api/soap/mantisconnect.wsdl` | WSDL (`backend/src/main/resources/soap/mantisconnect.wsdl`) |

Supported operations documented and implemented as a subset: `mc_version`, `mc_login`, `mc_projects_get_user_accessible`, `mc_project_get_issues`, `mc_issue_get`, `mc_issue_add`, `mc_issue_update`, `mc_issue_delete`, `mc_issue_notes_get`, `mc_issue_note_add`. Unsupported operations return SOAP fault. Hardening tests cover XXE/malformed XML rejection. This is **not** full MantisConnect parity; treat as `PARTIALLY_IMPLEMENTED` overall.

## 9. Configuration Switches Relevant to API

| Env var | Default in `application.yml` | Effect |
|---|---|---|
| `API_REST_ENABLED` | `true` | Registers Mantis REST controllers |
| `API_SOAP_ENABLED` | `true` | Registers SOAP controller |
| `API_TOKEN_ENABLED` | `true` | Enables API token auth/validation |
| `API_LOGGING_ENABLED` | `false` | Logs method/path/status/duration for `/api/rest` and `/api/soap` (no bodies/credentials) |
| `API_RATE_LIMIT_ENABLED` | `true` | Enables `ApiRequestFilter` sliding-window limiter |
| `API_RATE_LIMIT_RPM` | `120` | Requests per minute |
| `API_ATTACHMENT_MAX_BYTES` | `5242880` | Hard upload limit for web + REST; keep aligned with `spring.servlet.multipart` |

Additional relevant settings (auth/throttle/CORS/edition/secrets) are tabulated in [ARCHITECTURE.md](ARCHITECTURE.md#5-configuration).

## 9a. Platform / Observability Endpoints (Phase 12)

| Endpoint | Auth | Notes |
|---|---|---|
| `GET /actuator/health` (+ `/actuator/health/liveness`, `/actuator/health/readiness`) | Public | `show-details: never`; probes enabled in prod; optional mail health disabled by default (`MAIL_HEALTH_ENABLED=false`); verified `UP` live and in PostgreSQL IT |
| `GET /actuator/info` | Public | No secrets; not individually asserted in live test |
| `GET /actuator/metrics` (+ metric paths) | Authenticated (JWT/API token) | Verified `401` unauthenticated and `200` with admin JWT in live prod test |
| `GET /v3/api-docs` (+ `/v3/api-docs/**`) | Public | OpenAPI 3.0.1; title/version/description + JWT bearer security scheme; verified 148 paths locally |
| `GET /swagger-ui.html`, `/swagger-ui/**` | Public | Swagger UI; page render not individually asserted |

Every request passes through `CorrelationIdFilter` (`X-Correlation-Id` header + MDC key `correlationId`); logs use pattern `[corr=%X{correlationId:-}]`. nginx forwards `X-Correlation-Id: $request_id`. The filter never logs bodies, tokens, or attachment bytes. OpenAPI/Swagger are public by design; production deployment should front them with the same TLS/reverse-proxy controls as the UI. Unexpected API errors return generic `500` (`{"message":"Internal server error"}`); malformed JSON yields 400; oversized multipart yields `413`; integrity conflicts yield generic `409`. No Prometheus registry or structured JSON logging is configured.

## 10. Testing Status for API Layer

- `ApiCompatibilityIntegrationTest` (23 tests): JWT/token auth and revocation/listing secrecy, REST auth requirement, private project/issue/note visibility, role workflow (reporter cannot update/delete; developer resolve; manager reopen), issue CRUD round trip, enum numeric/name acceptance, pagination/sorting, structured errors, notes, attachment size limit, tags/relationships/monitors, SOAP version/login/issue get/add/update/delete/notes/faults/XXE/malformed, WSDL served.
- `ApiDisabledIntegrationTest` (3): disabled REST/SOAP endpoints not exposed; tokens rejected when token auth disabled.
- `ApiRateLimitIntegrationTest` (1): exceeding limit returns 429.
- Phase 12 observability: live prod-profile startup on PostgreSQL 18.4 verified health/correlation/OpenAPI contract (148 paths), login/JWT, metrics auth boundary; `PostgresIntegrationIT` also verified health/correlation/OpenAPI/login/JWT/metrics/projects; `CorrelationIdFilterTest` (2) covers safe header handling/generation; `StartupSecurityValidatorTest` (4) covers weak/default/placeholder secrets and CORS rejection.
- Not verified: real external MantisBT client interoperability, Postman collection execution, full MantisConnect operation/field parity, concurrent/multi-instance rate limiter/throttle behavior, API logging (disabled by default), `/actuator/info` body and Swagger UI HTML render, dedicated live assertion of generic 500 body / 413 multipart response. Full evidence: [TESTING.md](TESTING.md).
