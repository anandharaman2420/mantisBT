# Database & Schema

[Back to master skill](../../BUGTRACKER_AI_SKILL.md) · Related: [ARCHITECTURE.md](ARCHITECTURE.md) · [FEATURES.md](FEATURES.md) · [TESTING.md](TESTING.md) · [STATUS.md](STATUS.md)

**Snapshot:** 2026-12-25, Phase 13 Step 5 implementation in the uncommitted worktree on branch `feature/phase-11-project-controls`, starting HEAD `8a7a6a1`. Evidence: [`TESTING.md`](TESTING.md) · [`PRODUCTION_RUNBOOK.md`](../PRODUCTION_RUNBOOK.md). Steps 3–5 add no schema migration; the existing Step 2 V4 organization schema remains unchanged. Step 5 adds organization/member APIs and platform metadata administration; full module coverage and organization UI remain incomplete.

## 1. Runtime Database Setup

- Runtime database: **PostgreSQL 16** (`docker-compose.yml` uses `postgres:16`; CI PostgreSQL service uses `postgres:16`; JDBC driver `org.postgresql:postgresql`). Local Phase 12 verification used **PostgreSQL 18.4**.
- Development connection defaults in `backend/src/main/resources/application.yml`: `jdbc:postgresql://localhost:5432/mantis`, user `postgres`, password `root` (env overrides `DB_URL`, `DB_USER`, `DB_PASSWORD`). Compose reads `POSTGRES_DB/POSTGRES_USER/POSTGRES_PASSWORD` from `.env` (defaults `mantis`/`mantis`; password required) and passes the same values to the backend, so use matching env vars or `.env` for compose.
- **Production (`application-prod.yml`, `SPRING_PROFILES_ACTIVE=prod`):** no defaults; requires `DB_URL`, `DB_USER`, `DB_PASSWORD`; `StartupSecurityValidator` rejects empty/default/placeholder DB passwords (>= 12 chars); Flyway forced enabled; Hibernate `ddl-auto=validate`; `app.seed.sample-data=false`.
- **Development (`application.yml`):** Flyway enabled (`FLYWAY_ENABLED:true`, `baseline-on-migrate=true`, `baseline-version=0`, `validate-on-migrate`), then Hibernate `JPA_DDL_AUTO:update` (default) creates/alters any remaining entity-mapped schema. This keeps the convenient dev workflow while migrations are applied in order first.
- **Migrations:** `beforeMigrate.sql` callback plus `V1__phase10_agile_reports.sql`, `V2__phase11_dashboards_import_export.sql` (unchanged, checksums preserved), Phase 12 `V3__phase12_complete_schema_baseline.sql` (unchanged) and Phase 13 Step 2 `V4__phase13_organizations.sql` (new additive organization schema/backfill). See §4.
- **Tests:** unit/Spring-context tests (`application-test.yml`) use H2 in-memory PostgreSQL mode, `ddl-auto=create-drop`, Flyway disabled; test schemas come from Hibernate entity mapping. Real PostgreSQL DDL/Flyway behavior is covered separately by the explicit `postgres-it` Maven profile (`PostgresIntegrationIT` fresh DB V1–V4 migration + validate, `PostgresUpgradeIT` legacy Phase 11 schema + V2 history + V4 upgrade/backfill/idempotence) and was verified locally against disposable PostgreSQL 18.4 databases.

```mermaid
flowchart TB
  START["App starts against PostgreSQL"] --> BASE{"Existing tables?"}
  BASE -->|brand new DB| CALLBACK["Flyway callback beforeMigrate.sql<br/>creates minimal mantis_project_table,<br/>mantis_custom_field_table, mantis_bug_table"]
  BASE -->|existing pre-Flyway / imported DB| CALLBACK
  CALLBACK --> V1["Flyway V1<br/>mantis_agile_issue_event_table + indexes"]
  V1 --> V2["Flyway V2<br/>Phase 11 columns on bug/custom_field,<br/>config, board, custom field rule,<br/>dashboard*, import_job tables"]
  V2 --> V3["Flyway V3 (Phase 12)<br/>complete additive baseline:<br/>32 application tables IF NOT EXISTS,<br/>additive columns/indexes/guarded FKs"]
  V3 --> V4["Flyway V4 (Phase 13 Step 2)<br/>organizations + memberships,<br/>platform_admin, default org backfill,<br/>org ownership + per-org name uniques,<br/>last-owner trigger"]
  V4 --> PROFILE{"Spring profile?"}
  PROFILE -->|dev default| UPD["Hibernate ddl-auto=update<br/>adds any remaining entity schema"]
  PROFILE -->|prod| VAL["Hibernate ddl-auto=validate<br/>fails startup on schema mismatch"]
```

> **Dual schema management note:** development keeps `ddl-auto=update`; production validates against the Flyway schema (now including V4). V1–V4 are additive and guarded where they alter existing tables; H2 test schemas still differ from PostgreSQL (constraints/DDL types) — use `-Ppostgres-it` to validate real PostgreSQL behavior. Verified locally on PostgreSQL 18.4 in disposable IT databases; exact PostgreSQL 16 execution is via CI/compose and was not run locally (see [STATUS.md](STATUS.md)).

## 2. Entity/Table Inventory

33 JPA entities map to `mantis_*_table` tables plus one `@JoinTable` (`mantis_bug_tag_table`) = **34 application tables**; 33 repository interfaces. V3 creates/guards the original 32 tables; V4 adds the 2 organization tables and organization ownership columns to existing tables.

### Organizations / tenancy (Phase 13 Step 2)
| Table | Entity | Key columns / notes |
|---|---|---|
| `mantis_organization_table` | `Organization` | `id`, `name` (128), unique `slug` (64; deterministic default `default` / `Default Organization`), `enabled` (default true), `created_at` |
| `mantis_organization_member_table` | `OrganizationMember` | `id`, `organization_id` FK, `user_id` FK, `role` (`OWNER`/`ADMIN`/`MEMBER`, check constraint `ck_org_member_role`), `active` (default true), `created_at`; unique `(organization_id, user_id)`; org roles are membership-scoped and separate from project `access_level`; PostgreSQL trigger `trg_org_member_guard_last_owner` blocks deleting/deactivating/moving/demoting the last active OWNER (multiple OWNERs allowed) |

Organization ownership / scope columns added by V4:
- **FK to `mantis_organization_table`, NOT NULL:** `mantis_project_table.organization_id` (`fk_project_organization`), `mantis_tag_table.organization_id` (`fk_tag_organization`), `mantis_custom_field_table.organization_id` (`fk_custom_field_organization`), `mantis_news_table.organization_id` (`fk_news_organization`), `mantis_filters_table.organization_id` (`fk_saved_filter_organization`), `mantis_user_api_token_table.organization_id` (`fk_api_token_organization`). Each has an organization lookup index.
- **Plain indexed id (no FK):** `mantis_agile_issue_event_table.organization_id` (`idx_agile_event_organization_time` on `(organization_id, event_time)`) so append-only evidence survives project/organization cleanup.
- **Explicit platform admin:** `mantis_user_table.platform_admin` boolean NOT NULL DEFAULT FALSE (independent of `access_level` and organization roles).

### Core issue tracking
| Table | Entity | Key columns / notes |
|---|---|---|
| `mantis_user_table` | `User` | `id`, unique `username` (191), `password` (BCrypt or legacy MD5), `realname`, `email`, `access_level` (default 25), `enabled`, `protected`, `date_created`, `last_visit`, `login_count`, `email_enabled`, `platform_admin` (explicit platform-administrator flag, default false; set only for seeded admin or explicit future action) |
| `mantis_project_table` | `Project` | `id`, `name` (128; **unique per `(organization_id, name)`** via `uk_project_org_name`, no longer global unique), `organization_id` (FK NOT NULL, index), `description`, `status`, `enabled`, `view_state` (10 public/50 private), `parent_id` (self-FK, one parent), `inherit_parent` (boolean default true); parent/child must belong to same organization |
| `mantis_project_user_list_table` | `ProjectUser` | explicit project membership `(project_id, user_id)`, `access_level`; unique constraint on entity `(project_id, user_id)` |
| `mantis_category_table` | `Category` | `project_id`, `name` (128), default handler `user_id`; inherited from parent projects when configured |
| `mantis_project_version_table` | `ProjectVersion` | `project_id`, `version` (64), `description`, `released`, `obsolete`, `date_order` |
| `mantis_bug_table` | `Issue` | Merged bug + text (description/steps/additional_information stored directly). Fields include project, reporter, handler, duplicate_id, category, priority/severity/reproducibility/status/resolution/eta/projection, platform/os/os_build, version/fixed_in_version/target_version, view_state, summary, description, steps_to_reproduce, additional_information, sticky, dates, issue_type (default 10), parent_issue_id (self-FK), epic_id, story_points, acceptance_criteria, start_date, due_date, backlog_rank, external_key, audit columns (`last_status_change`, `last_status_change_by_id`, `assigned_date/by`, `resolved_date`, `closed_date`, `reopened_date`, `fixed_date`, `sprint_added_date`, `sprint_removed_date`, `last_comment_date`, `last_updated_by_id`, `audit_backfilled`). Many-to-many tags via `mantis_bug_tag_table`. |
| `mantis_bug_tag_table` | `Issue.tags` join table | `bug_id` + `tag_id` join |
| `mantis_tag_table` | `Tag` | `organization_id` (FK NOT NULL, index), `name` (100; unique per `(organization_id, name)` via `uk_tag_org_name`), `description`, `user_id` creator, `date_created` |
| `mantis_bugnote_table` | `Note` | Merged note + text: `bug_id`, reporter, `text`, `view_state` (10 public/50 private), `date_submitted`, `last_modified`, `note_type` (0 note, 1 reminder, 2 time tracking), `time_tracking` minutes default 0 |
| `mantis_bug_file_table` | `Attachment` | `bug_id`, `user_id`, `filename`, `filesize`, `file_type`, `date_added`, `content` (`bytea`, Hibernate `@JdbcTypeCode(VARBINARY)`); 5MB app limit |
| `mantis_bug_history_table` | `IssueHistory` | `bug_id` (indexed), `user_id`, `field_name`, `old_value`, `new_value`, `date_modified`, `type` (history type constants 0–26) |
| `mantis_bug_monitor_table` | `IssueMonitor` | `bug_id`, `user_id`, `date_created`; monitor watchers |
| `mantis_bug_relationship_table` | `IssueRelationship` | `source_bug_id`, `destination_bug_id`, `relationship_type` (0 duplicate of, 1 related to, 2 parent of, 3 child of, 4 has duplicate) |
| `mantis_news_table` | `News` | `organization_id` (FK NOT NULL, index; from project when project-scoped, else creator's resolved org), project, poster, `date_posted`, `last_modified`, `view_state`, `headline` (64), `body` |
| `mantis_filters_table` | `SavedFilter` | `organization_id` (FK NOT NULL, index; from project or user's resolved org), owner `user_id`, optional `project_id`, `name`, `is_public` (default false), `filter_string` JSON criteria (Phase 11 public sharing project-scoped) |

### Custom fields
| Table | Entity | Key columns / notes |
|---|---|---|
| `mantis_custom_field_table` | `CustomField` | `organization_id` (FK NOT NULL, index), `name` (64; unique per `(organization_id, name)` via `uk_custom_field_org_name`), `description` (V2), `type`, `possible_values`, `default_value`, `valid_regexp`, access levels read/write, length min/max, require/display report/update/resolved/closed flags, filter_by |
| `mantis_custom_field_project_table` | `CustomFieldProject` | link `(field_id, project_id)`, `sequence`; inherited links resolved via project ancestry |
| `mantis_custom_field_string_table` | `CustomFieldValue` | `(field_id, bug_id, value)` per-issue values |
| `mantis_custom_field_rule_table` | `CustomFieldRule` | V2: `(field_id, issue_type)` unique, required/visible/editable flags, `edit_access_level`, `sequence`, `default_value`; issue type 0 = fallback all types |

### Agile
| Table | Entity | Key columns / notes |
|---|---|---|
| `mantis_sprint_table` | `Sprint` | project, `name` (128), `goal`, dates, `status` (FUTURE/ACTIVE/COMPLETED), created_by/at, updated_at, started_at, completed_at; indexes on project/status/dates |
| `mantis_sprint_issue_table` | `SprintIssue` | sprint/issue membership (`sprint_id`, `issue_id`), added_by/at; indexes on sprint/issue |
| `mantis_sprint_history_table` | `SprintHistory` | `sprint_id` (indexed), `user_id`, `event_type`, `details`, `created_at` |
| `mantis_kanban_wip_table` | `KanbanWipLimit` | legacy per-project/status WIP limits (`project_id`, `status`, `wip_limit`); still synced/used alongside board config |
| `mantis_board_column_table` | `BoardColumn` | V2 configurable columns: `project_id`, `board_type` (SCRUM/KANBAN), optional `user_id` personal, `name`, `position`, `status_ids` CSV, `status_category`, `wip_limit`, `hidden`, `filter_json`, `card_fields`; indexes on project and (project, board_type, position) |
| `mantis_agile_issue_event_table` | `AgileIssueEvent` | **Append-only reporting ledger** (V1). Denormalized `organization_id` (V4 plain indexed id, no FK), project/issue/sprint/issue fields + `event_type`, `event_time`, `source`, `source_id`, `old_value/new_value`, numeric variants, `actor_id`, `details`, `legacy`, `created_at`; no FKs to bug/sprint/user so records survive issue deletion; unique `(source, source_id)`; indexes for project+time, project+event_type, sprint+time, issue+time, assignee, epic, project+target_version, organization+time. Event type constants in `AgileEventType` (issue/sprint lifecycle/membership events). |

### Project configuration, dashboards, import/export, tokens
| Table | Entity | Key columns / notes |
|---|---|---|
| `mantis_project_config_table` | `ProjectConfiguration` | V2, one row per project (unique project_id): JSON `TEXT` columns `board_config`, `filter_config`, `custom_field_config`, `bug_aging_config`, `audit_config`, `dashboard_defaults`, `import_export_config`, `status_category_config`, `report_visibility_config`; `updated_at`/`updated_by` |
| `mantis_project_config_history_table` | `ProjectConfigHistory` | V2: project_id, `section` (40), old/new JSON, changed_by, changed_at; audit of config changes |
| `mantis_dashboard_table` | `Dashboard` | V2: project_id, owner_id, name, description, visibility (PRIVATE default), view_access_level, is_default, layout_json, template_key, timestamps, updated_by |
| `mantis_dashboard_share_table` | `DashboardShare` | dashboard_id, user_id, access_level, can_edit; indexes dashboard |
| `mantis_dashboard_widget_table` | `DashboardWidget` | dashboard_id, widget_type, title, query_json, visualization, config_json, position/width/height, refresh_seconds, timestamps |
| `mantis_import_job_table` | `ImportJob` | V2: project_id, user_id, filename, mode, status, total/new/updated/skipped/failed counts, report_json, file_checksum, idempotency_key, error_message, created/started/finished timestamps; indexes project, user |
| `mantis_user_api_token_table` | `ApiToken` | `organization_id` (FK NOT NULL, index; resolved creator org at creation), user_id, name, `token_hash` (SHA-256 hex, unique), enabled, date_created, date_last_used; index on user; no raw token stored |

### Status/agile reference enums (not tables)
`Lookups` defines numeric Mantis values (project must preserve):
- access: 0/10/25/40/55/70/90; statuses: 10 new, 20 feedback, 30 acknowledged, 40 confirmed, 50 assigned, 80 resolved, 90 closed; resolutions 10–90; priorities 10–60; severities 10–80; view state public 10 / private 50; note types 0/1/2; issue types bug 10 / task 20 / user story 30 / epic 40 / subtask 50; methodology basic 10 / scrum 20 / kanban 30; history types 0–26.
- `StatusCategory` workflow-independent categories: `TO_DO`, `IN_PROGRESS`, `DONE`; unknown ids fall back to `TO_DO` (safe non-done default); configurable via `app.reports.status-categories` and project `statusCategories` overrides.
- `SprintStatus`: `FUTURE`, `ACTIVE`, `COMPLETED`.
- `Edition`/`Feature`: entitlements source of truth (see FEATURES.md).

## 3. ER Diagram (Core Relationships, Simplified)

```mermaid
erDiagram
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_ORGANIZATION_MEMBER_TABLE : memberships
    MANTIS_USER_TABLE ||--o{ MANTIS_ORGANIZATION_MEMBER_TABLE : belongs_to
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_PROJECT_TABLE : owns
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_TAG_TABLE : owns
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_CUSTOM_FIELD_TABLE : owns
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_NEWS_TABLE : owns
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_FILTERS_TABLE : owns
    MANTIS_ORGANIZATION_TABLE ||--o{ MANTIS_USER_API_TOKEN_TABLE : owns
    MANTIS_USER_TABLE ||--o{ MANTIS_PROJECT_USER_LIST_TABLE : membership
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_PROJECT_USER_LIST_TABLE : members
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_PROJECT_TABLE : parent_of
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_CATEGORY_TABLE : categories
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_PROJECT_VERSION_TABLE : versions
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_BUG_TABLE : issues
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_NEWS_TABLE : news
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_SPRINT_TABLE : sprints
    MANTIS_PROJECT_TABLE ||--|| MANTIS_PROJECT_CONFIG_TABLE : config
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_DASHBOARD_TABLE : dashboards
    MANTIS_PROJECT_TABLE ||--o{ MANTIS_IMPORT_JOB_TABLE : import_jobs
    MANTIS_USER_TABLE ||--o{ MANTIS_BUG_TABLE : reporter_or_handler
    MANTIS_USER_TABLE ||--o{ MANTIS_BUGNOTE_TABLE : notes
    MANTIS_USER_TABLE ||--o{ MANTIS_BUG_FILE_TABLE : uploads
    MANTIS_USER_TABLE ||--o{ MANTIS_FILTERS_TABLE : saved_filters
    MANTIS_USER_TABLE ||--o{ MANTIS_USER_API_TOKEN_TABLE : api_tokens
    MANTIS_CATEGORY_TABLE ||--o{ MANTIS_BUG_TABLE : categorizes
    MANTIS_BUG_TABLE ||--o{ MANTIS_BUG_TABLE : parent_issue
    MANTIS_BUG_TABLE ||--o{ MANTIS_BUGNOTE_TABLE : notes
    MANTIS_BUG_TABLE ||--o{ MANTIS_BUG_FILE_TABLE : attachments
    MANTIS_BUG_TABLE ||--o{ MANTIS_BUG_HISTORY_TABLE : history
    MANTIS_BUG_TABLE ||--o{ MANTIS_BUG_MONITOR_TABLE : monitors
    MANTIS_BUG_TABLE ||--o{ MANTIS_BUG_RELATIONSHIP_TABLE : relations
    MANTIS_BUG_TABLE ||--o{ MANTIS_CUSTOM_FIELD_STRING_TABLE : field_values
    MANTIS_BUG_TABLE ||--o{ MANTIS_SPRINT_ISSUE_TABLE : sprint_membership
    MANTIS_BUG_TABLE }o--o{ MANTIS_TAG_TABLE : bug_tag
    MANTIS_CUSTOM_FIELD_TABLE ||--o{ MANTIS_CUSTOM_FIELD_PROJECT_TABLE : linked
    MANTIS_CUSTOM_FIELD_TABLE ||--o{ MANTIS_CUSTOM_FIELD_STRING_TABLE : values
    MANTIS_CUSTOM_FIELD_TABLE ||--o{ MANTIS_CUSTOM_FIELD_RULE_TABLE : rules
    MANTIS_SPRINT_TABLE ||--o{ MANTIS_SPRINT_ISSUE_TABLE : contains
    MANTIS_SPRINT_TABLE ||--o{ MANTIS_SPRINT_HISTORY_TABLE : history
    MANTIS_DASHBOARD_TABLE ||--o{ MANTIS_DASHBOARD_SHARE_TABLE : shares
    MANTIS_DASHBOARD_TABLE ||--o{ MANTIS_DASHBOARD_WIDGET_TABLE : widgets
```

The Agile ledger `mantis_agile_issue_event_table` is intentionally **not FK-linked** to these tables (denormalized ids only), including its V4 `organization_id` (plain indexed column with no FK) so evidence survives cleanup.

## 4. Flyway Migrations (Exact Contents Summary)

### `beforeMigrate.sql` (Flyway callback)
Creates minimal placeholder tables if absent so V2 statements/FKs can run on a brand-new DB before Hibernate:
- `mantis_project_table (id PK)`
- `mantis_custom_field_table (id PK)`
- `mantis_bug_table (id PK, project_id NOT NULL)`
On an existing DB these are no-ops (`IF NOT EXISTS`).

### `V1__phase10_agile_reports.sql`
- Creates `mantis_agile_issue_event_table` with all denormalized columns above, `PRIMARY KEY (id)`, `UNIQUE (source, source_id)` (`uk_agile_event_source`), `CHECK (length(event_type) > 0)`.
- Creates indexes: `idx_agile_event_project_time`, `idx_agile_event_project_type`, `idx_agile_event_sprint_time`, `idx_agile_event_issue_time`, `idx_agile_event_assignee`, `idx_agile_event_epic`, `idx_agile_event_target_version`.

### `V2__phase11_dashboards_import_export.sql`
- Adds to `mantis_bug_table` (guarded `ALTER TABLE IF EXISTS ... ADD COLUMN IF NOT EXISTS`): `external_key`, `last_status_change`, `last_status_change_by_id`, `assigned_date`, `assigned_by_id`, `resolved_date`, `closed_date`, `reopened_date`, `fixed_date`, `sprint_added_date`, `sprint_removed_date`, `last_comment_date`, `last_updated_by_id`, `audit_backfilled` (NOT NULL DEFAULT FALSE).
- Adds unique index `ux_bug_project_external_key_phase11 (project_id, external_key)` and indexes `idx_bug_external_key`, `idx_bug_last_status_change`, `idx_bug_resolved_date`.
- Adds `mantis_custom_field_table.description TEXT`.
- Creates `mantis_project_config_table` with unique `uk_project_config_project`, all nine JSON config columns, timestamps/updater + project index.
- Creates `mantis_project_config_history_table` + project index.
- Creates `mantis_board_column_table` with FK to project, columns/indexes as listed.
- Creates `mantis_custom_field_rule_table` with unique `(field_id, issue_type)` and FK to custom field, field index.
- Creates `mantis_dashboard_table` (FK project), `mantis_dashboard_share_table` (FK dashboard), `mantis_dashboard_widget_table` (FK dashboard) with indexes.
- Creates `mantis_import_job_table` with FK project and indexes project/user.

### `V3__phase12_complete_schema_baseline.sql` (Phase 12)
Complete additive baseline generated from the Hibernate schema (PostgreSQL dialect):
- Creates all **32 application tables** (`CREATE TABLE IF NOT EXISTS`) — the 31 entity tables plus the `mantis_bug_tag_table` join table — covering core, custom fields, Agile, project config/history, dashboard/share/widget, import job and API token tables.
- Adds missing columns/indexes on existing tables additively (no `DROP TABLE`/`DROP COLUMN`); creates business-key unique indexes (e.g. external keys/other unique business keys) and foreign keys only when not already present, using case-insensitive `pg_constraint` name checks.
- Designed to complete placeholder/pre-existing tables created by `beforeMigrate.sql` or earlier Hibernate-managed schemas while preserving existing/imported/Phase 10/11 rows and Flyway history.
- Verified locally on PostgreSQL 18.4 by `PostgresIntegrationIT` (fresh DB: V1–V3 apply then Hibernate `validate`; all 32 application tables present) and `PostgresUpgradeIT` (legacy Phase 11 Hibernate schema + Flyway V2 history + legacy rows including attachment bytes: V3 applies, `validate` passes, data preserved, second migrate idempotent). Also verified on a clone of the local pre-Phase-12 `mantis` DB (33 users, 1 project, 35 issues, 3 notes, 4 files; all counts preserved after V3 + `validate`).

### `V4__phase13_organizations.sql` (Phase 13 Step 2)
Additive migration after V3; V1–V3 remain byte-identical (SHA-256: V1 `6E0570F7…527B`, V2 `4E455996…502B`, V3 `EF4908D0…20A`, `beforeMigrate.sql` `8916746B…97E3`). On fresh databases V3 creates the original 32 tables, then V4 adds:
- Creates `mantis_organization_table` (unique `uk_organization_slug`) and `mantis_organization_member_table` (unique `uk_org_member_org_user`, check `ck_org_member_role` in OWNER/ADMIN/MEMBER).
- Adds `mantis_user_table.platform_admin` boolean NOT NULL DEFAULT FALSE (additive column, existing rows false); marks username `administrator` as platform admin **only when** it exists, is currently false, and no platform admin already exists. Legacy `access_level >= 90` does not imply platform admin.
- Inserts the deterministic default organization (`name='Default Organization'`, `slug='default'`, enabled) if absent.
- Backfills default-org memberships for every user: `access_level >= 90` → `OWNER`, otherwise `MEMBER`; active=true; existing membership rows are left untouched.
- Adds nullable `organization_id` columns then backfills: all `Project`/`Tag`/`CustomField` rows → default org; `News`/`SavedFilter` → project's organization when resolvable else default; `ApiToken` → creator's active/default membership org else default; `AgileIssueEvent` → project's organization when resolvable else default. Then sets all seven NOT NULL.
- Catalog-guarded drop of any single-column UNIQUE constraint or unique index on `name` for project/tag/custom-field tables (covers Hibernate inline uniques, bootstrap/legacy schemas and V3 `ux_*_phase12` indexes). Adds per-org unique constraints `uk_project_org_name`, `uk_tag_org_name`, `uk_custom_field_org_name` on `(organization_id, name)`.
- Adds guarded FKs (`fk_project_organization`, `fk_tag_organization`, `fk_custom_field_organization`, `fk_news_organization`, `fk_saved_filter_organization`, `fk_api_token_organization`, `fk_org_member_organization`, `fk_org_member_user`) and indexes (`idx_project_organization`, `idx_tag_organization`, `idx_custom_field_organization`, `idx_news_organization`, `idx_filter_organization`, `idx_api_token_organization`, `idx_agile_event_organization_time`, `idx_org_member_user`, `idx_org_member_org_role_active`). Agile ledger keeps plain indexed `organization_id` without FK.
- Creates PostgreSQL trigger `trg_org_member_guard_last_owner` / function `mantis_org_member_guard_last_owner()` rejecting DELETE or UPDATE that removes/deactivates/moves/demotes the last active OWNER of an organization. Multiple active OWNERs are allowed; demoting one of two is allowed.

Verified locally on password-protected disposable PostgreSQL 18.4 databases by `PostgresIntegrationIT` (8 tests: fresh V1–V4 apply, Hibernate `validate`, 34 `mantis_%` tables, V4 constraints/indexes/FKs, default org seeded admin OWNER + platform_admin, per-org uniqueness, role check and last-owner guard) and `PostgresUpgradeIT` (2 tests: legacy Phase 11 fixture rows upgraded via V4 with all IDs/data preserved, backfill assertions, second migration idempotent). See [TESTING.md](TESTING.md). Non-failing warnings observed: Flyway newer-PostgreSQL support notice; legacy fixture null `view_state` warning from `AuditBackfillRunner`. V4 has **not** been applied to the real local `mantis` database or live prod startup.

### Migration strategy and upgrade path
- **Fresh PostgreSQL database:** Flyway runs `beforeMigrate.sql`, V1, V2, V3, V4; production then validates via Hibernate (`ddl-auto=validate`), development may run `update` afterwards.
- **Existing Flyway-managed database:** existing baseline/V1/V2/V3 history is preserved; V4 is additive/guarded and runs once; startup validates in prod. **(V4 upgrade on a user/prod database is still pending; only disposable IT DBs were exercised.)**
- **Existing pre-Flyway/imported Mantis database:** baseline-on-migrate=0 records a baseline, then V1–V4 apply additively (guarded DDL). H2 tests do not validate these SQL files; use the `postgres-it` suite and a restored backup copy to rehearse upgrades.
- **Never edit already-applied V1/V2/V3/V4** (checksum validation would fail); add a new `V5+` migration for future schema changes.
- **Backup/restore (Phase 12 verification, pre-V4):** `scripts/backup-postgres.sh` (custom-format `pg_dump` + `.sha256`) and `scripts/restore-postgres.sh` (checksum verification, `--yes` guard, `pg_restore --clean --if-exists --no-owner --no-privileges --single-transaction --exit-on-error`). Attachment bytes live in `mantis_bug_file_table.content` (`bytea`) and are included in dumps. Phase 12 restored a V3-era database with 33 tables (32 app + history), 4 Flyway history rows, 33 users, 1 project, 35 issues, 3 notes, 4 attachments and 2,491,700 attachment bytes; not rerun after V4. See [PRODUCTION_RUNBOOK.md](../PRODUCTION_RUNBOOK.md).

## 5. Seed Data and Import

- `DataSeeder`: ensures the default organization exists (`OrganizationService.defaultOrganization()`), creates the administrator from `app.seed.*` **only when `mantis_user_table` is empty** (blank password rejected; restarting with a different `ADMIN_PASSWORD` does **not** reset an existing password — verified live in prod during Phase 12), sets the seeded admin's explicit `platform_admin=true`, and adds its default-org `OWNER` membership. `Sample Project` (attached to the default org) + `General` category are seeded only when `app.seed.sample-data=true` (default true in dev; **false** in production) and project table is empty. No sample issues.
- **Tenant context is not schema state:** Step 3 uses the authenticated principal and existing organization membership rows; it adds no migration or new database field. `OrganizationService.organizationForUser(user)` remains a legacy/default data-assignment fallback but has no authorization meaning and must not be used to select request tenant context. The security layer validates JWT organization claims and API-token organization scope against current enabled membership.
- `tools/import_mantis.py` reads a live MantisBT MySQL/MariaDB or PostgreSQL database and copies into this application's schema (one-time; optional `--wipe`; `--dry-run`; `--verify-only`; `--files-dir` for disk attachments). IDs preserved for issues, notes, projects, users, tags, history. Reconciliation compares counts/status groupings + SHA-256 digests over issues/notes/time/history. See `tools/IMPORT.md`.
- Importer tests under `tools/tests` generate target schema from JPA entities via `entity_ddl.py`; **not executed locally in Phase 12/13 Step 2** (`pgserver`/`psycopg2`/`pymysql` missing) and MySQL tests need `mysqld`. CI defines a PostgreSQL-source importer job. Legacy import compatibility with V4 NOT NULL `organization_id` columns has not been verified/updated in Step 2. See [TESTING.md](TESTING.md).

## 6. Deployment, Backup and Production Checks

- Compose (`docker-compose.yml`) runs `postgres:16` with named volume `pgdata`, healthcheck `pg_isready`, and a backend using the `prod` profile; backend waits for PostgreSQL healthy. Docker runtime was not executed locally in Phase 12 (see [STATUS.md](STATUS.md)).
- Flyway history in verified prod startup (Phase 12, pre-V4) contained versions `1`, `2`, `3` all successful; `public` had 33 tables (32 application + `flyway_schema_history`), 1 seeded admin, 0 projects with sample data disabled. With V4, expected fresh schema is 34 application tables + `flyway_schema_history`; verified locally in disposable PostgreSQL 18.4 IT DBs, not yet on live prod.
- Backup/restore procedures, required prod env/secrets, upgrade rehearsal steps, rollback and release procedure are documented in [PRODUCTION_RUNBOOK.md](../PRODUCTION_RUNBOOK.md). Backups are external/cron responsibility; no in-app backup scheduler exists.
- H2 vs real PostgreSQL: current Step 5 clean full H2 suite passes 184 tests / 27 classes, including 4 focused organization management tests. The earlier Step 2 run passed 10 real-PostgreSQL ITs on disposable local PostgreSQL 18.4 databases (8 fresh + 2 legacy V4 upgrade/backfill/idempotence); PostgreSQL was not rerun for Steps 3–5. CI configures PostgreSQL 16; PG16 was not executed locally. See [TESTING.md](TESTING.md).

## 7. Data Integrity Rules to Preserve

- Do not change Mantis numeric enum values stored in existing/imported data.
- History/agile ledger/audit are append/derived records; don't delete agile events when deleting issues (ledger must survive issue deletion; V1 comment explicit).
- `mantis_agile_issue_event_table` unique `(source, source_id)` prevents duplicate event extraction/backfill; keep idempotent.
- `IssueAuditService.backfillBatch` only derives audit columns from existing history; missing events remain null; `audit_backfilled` marker makes runner idempotent.
- Deleting an issue must detach children/epic links and delete dependent rows while preserving ledger snapshot; verify service changes against tests/spec.
- Saved-filter legacy public filters without project remain visible only to creator (Phase 11 test); public sharing requires project and project config permission.
- External keys in import: unique per `(project_id, external_key)`; legacy keys `ISSUE-<id>` supported by import (V2 unique index allows multiple NULLs in PostgreSQL).
- Organization integrity (V4): every tenant root row must reference an existing organization; project/tag/custom-field names are unique only within `(organization_id, name)`; memberships are unique per `(organization_id, user_id)`; roles limited to OWNER/ADMIN/MEMBER; last active OWNER removal/demotion is blocked by trigger. Platform admin is explicit (`User.platformAdmin`), never inferred from legacy `access_level`; org roles never replace project access levels. Agile ledger `organization_id` intentionally has no FK so append-only evidence survives cleanup.
