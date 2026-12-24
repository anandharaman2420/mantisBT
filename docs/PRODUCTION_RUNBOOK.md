# Production Runbook — Phase 12

This runbook documents the production configuration, deployment, database migration, observability, backup/restore, and release procedures for BugTracker. It describes what has been implemented and what has actually been verified; see [TESTING.md](ai/TESTING.md) for the evidence record.

## 1. Production topology

`docker-compose.yml` defines three services:

| Service | Image / build | Port (default host → container) | Purpose |
|---|---|---|---|
| `postgres` | `postgres:16` | `5432 → 5432` | Persistent PostgreSQL database (`pgdata` volume) |
| `backend` | `backend/Dockerfile` (Spring Boot jar, non-root `spring` user) | `8080 → 8080` | Web/API, Flyway migrations, Actuator, OpenAPI |
| `frontend` | `frontend/Dockerfile` (Angular build served by nginx) | `8081 → 80` | SPA + `/api/` reverse proxy to `backend:8080` |

The backend container runs with `SPRING_PROFILES_ACTIVE=prod`. The frontend nginx config adds security headers, allows 10 MB uploads, and forwards `X-Correlation-Id: $request_id` to the backend.

> Status: the Docker files and compose configuration are implemented, but were **not built or run locally** during Phase 12 because Docker CLI/Compose/engine are not installed on the verification machine. CI contains build and full-stack compose smoke jobs. Treat Docker runtime as implemented-not-fully-verified until those jobs (or a local Docker run) pass.

## 2. Required production configuration

Copy `.env.example` to `.env` and replace every secret. The backend `prod` profile (`backend/src/main/resources/application-prod.yml`) has **no secret defaults** and `StartupSecurityValidator` refuses to start when configuration is unsafe.

| Variable | Required | Rule / note |
|---|---|---|
| `DB_URL` | yes | Full JDBC URL, e.g. `jdbc:postgresql://postgres:5432/mantis` |
| `DB_USER` | yes | Database role |
| `DB_PASSWORD` | yes | At least 12 characters; not a known default/placeholder |
| `JWT_SECRET` | yes | At least 32 random characters; not a known default/placeholder/example value |
| `ADMIN_PASSWORD` | yes | At least 12 characters; not a default/placeholder. Used **only** when the user table is empty; restarts never reset an existing password |
| `CORS_ORIGINS` | yes | Comma-separated explicit origins; wildcard `*` is rejected |
| `APP_BASE_URL` | yes | Public base URL used in notification links, e.g. `https://bugs.example.com` |
| `ADMIN_USERNAME` | no (default `administrator`) | Initial administrator username |
| `ADMIN_EMAIL` | no (default `root@localhost`) | Initial administrator e-mail |
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | compose | Used to initialize PostgreSQL; password must match `DB_PASSWORD` |
| `MAIL_ENABLED`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USER`, `MAIL_PASSWORD`, `MAIL_AUTH`, `MAIL_STARTTLS`, `MAIL_FROM` | no | Mail disabled by default. `/actuator/health` does not include mail health unless `MAIL_HEALTH_ENABLED=true` |
| `API_REST_ENABLED`, `API_SOAP_ENABLED`, `API_TOKEN_ENABLED`, `API_LOGGING_ENABLED`, `API_RATE_LIMIT_ENABLED`, `API_RATE_LIMIT_RPM`, `API_ATTACHMENT_MAX_BYTES` | no | Mantis compatibility layer switches / limits |
| `LOGIN_THROTTLE_ENABLED`, `LOGIN_MAX_FAILURES` | no | Brute-force protection (enabled by default, in-memory per instance) |
| `FRONTEND_PORT`, `BACKEND_PORT`, `POSTGRES_PORT` | no | Host port overrides for compose |

Startup safety properties:

- Production sets `spring.jpa.hibernate.ddl-auto=validate` and `app.seed.sample-data=false`.
- Startup fails if required placeholders are missing or if any of the secret checks above fail. Unit tests cover weak/default/placeholder secrets and wildcard CORS; live startup without required DB URL failed closed.
- The administrator is created only when `mantis_user_table` is empty. Restarting with a different `ADMIN_PASSWORD` does **not** change an existing administrator password (verified live).
- Development defaults (`application.yml`) remain convenient: `DB_URL=jdbc:postgresql://localhost:5432/mantis`, `DB_USER=postgres`, `DB_PASSWORD=root`, `ADMIN_PASSWORD=root`, `JPA_DDL_AUTO=update`, `SEED_SAMPLE_DATA=true`. Never use these defaults for a shared/production deployment.

## 3. Database schema and migrations

Flyway runs automatically on backend startup (`classpath:db/migration`, `baseline-on-migrate=true`, `baseline-version=0`, `validate-on-migrate=true`).

| Migration | Content |
|---|---|
| `beforeMigrate.sql` | Callback creating minimal placeholder tables on brand-new/pre-Flyway databases |
| `V1__phase10_agile_reports.sql` | Append-only Agile reporting event ledger + indexes (unchanged) |
| `V2__phase11_dashboards_import_export.sql` | Phase 11 dashboard/import/config/board/custom-field-rule additions (unchanged) |
| `V3__phase12_complete_schema_baseline.sql` | Complete additive baseline generated from the Hibernate model: 32 application tables (`IF NOT EXISTS`), additive columns, indexes, business-key unique indexes and guarded foreign keys (`pg_constraint` name checks). No `DROP`/destructive statements. |

Modes:

- **Development:** migrations V1–V3 apply first, then Hibernate `JPA_DDL_AUTO=update` (default) retains the existing convenient workflow.
- **Production:** migrations V1–V3 apply/validate, then Hibernate only validates the schema (`ddl-auto=validate`). Any schema/entity mismatch fails startup.
- **Fresh PostgreSQL:** V1–V3 create the complete expected schema; `beforeMigrate` placeholder tables are completed additively by V3.
- **Existing/imported/Phase 10–11 database:** existing Flyway baseline/V1/V2 history is preserved, V3 is additive and idempotent, and existing rows are preserved.
- **H2 vs PostgreSQL:** normal unit tests still use H2 (`MODE=PostgreSQL`), Flyway disabled, `ddl-auto=create-drop`, and do not prove PostgreSQL DDL. Real PostgreSQL verification uses the explicit `postgres-it` Maven profile (`mvn -Ppostgres-it verify`) and the separate scripts below.

Verified locally against PostgreSQL **18.4** (local installation; compose/CI target PostgreSQL 16):

- Fresh database: V1–V3 + Hibernate validate, all 32 application tables, health/OpenAPI/correlation/auth/metrics, JPA persistence of issue/attachment bytes/Agile event/dashboard widget/import job, constraints + rollback (`PostgresIntegrationIT`, 4 tests).
- Upgrade fixture: Phase 11 Hibernate schema + Flyway V2 history + legacy rows including attachment bytes → V3 applied preserving data, validate passes, second migrate idempotent (`PostgresUpgradeIT`, 2 tests).
- Clone of the local pre-Phase-12 `mantis` database (baseline/V1/V2; 33 users, 1 project, 35 issues, 3 notes, 4 files): V3 applied, startup with `JPA_DDL_AUTO=validate` succeeded, all counts preserved, login and issue API worked.

### Upgrading an existing database safely

1. Take and checksum a backup (`scripts/backup-postgres.sh`) and confirm it can be restored into a scratch database.
2. Rehearse the upgrade on a restored copy first.
3. Stop/avoid multiple old backend writers, deploy the new backend with the production profile, and let Flyway apply pending migrations.
4. Verify `/actuator/health`, Flyway history (`V3` success), startup logs, and row counts on key tables.
5. Do not edit or renumber existing applied migrations (`V1`/`V2` checksums must remain stable).

## 4. Deploy with Docker Compose

```bash
cp .env.example .env
# Edit .env: replace POSTGRES_PASSWORD, JWT_SECRET, ADMIN_PASSWORD and set public URLs/origins.
docker compose up -d --build
docker compose ps
docker compose logs -f backend
```

Health checks:

- PostgreSQL: `pg_isready`
- Backend: `GET http://localhost:8080/actuator/health` returns `{"status":"UP"}`
- Frontend: `GET http://localhost:8081/` returns the Angular app; `/api/...` is proxied to the backend

Stop without deleting data: `docker compose down`. Delete database volume too (destructive): `docker compose down -v`.

## 5. Observability, health and API contract

| Endpoint | Auth | Notes |
|---|---|---|
| `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | Public | Details never shown publicly; mail health disabled by default |
| `/actuator/info` | Public | No secrets |
| `/actuator/metrics` (and metric names) | Authenticated | JWT or API token |
| `/v3/api-docs` | Public | OpenAPI 3 contract (verified `3.0.1`, 148 paths locally); JWT bearer security scheme configured |
| `/swagger-ui.html`, `/swagger-ui/**` | Public | Swagger UI |

- Every request gets `X-Correlation-Id` echoed in the response; an incoming value is accepted only if it is 1–64 chars of `[A-Za-z0-9._-]`, otherwise a UUID is generated. Logs include `[corr=<id>]` via MDC. nginx forwards `X-Correlation-Id: $request_id`.
- Structured request bodies, tokens, passwords, secrets, and attachment bytes are not logged. Unexpected API errors log server-side and return a generic `{"message":"Internal server error"}`; oversized uploads return `413` with a safe message; DB integrity violations return generic `409`.
- Production error responses disable message/exception/stacktrace/binding details.
- Metrics are JSON through Actuator; no Prometheus registry/endpoint is configured.

## 6. Backup and restore

Attachments are stored in `mantis_bug_file_table.content` (`bytea`), so a database dump includes attachment bytes. Scripts require Bash + PostgreSQL client tools (`pg_dump`, `pg_restore`, optionally `sha256sum`/`shasum`) and honor `PGHOST`/`PGPORT`/`PGUSER`/`PGPASSWORD` or `DB_HOST`/`DB_PORT`/`DB_USER`/`DB_PASSWORD`/`DB_NAME`:

```bash
# Backup (custom format + .sha256 checksum)
DB_NAME=mantis scripts/backup-postgres.sh ./backups

# Restore into a NEW empty database (recommended), after stopping the backend:
createdb -h localhost -U postgres mantis_restored
scripts/restore-postgres.sh ./backups/mantis-<stamp>.dump mantis_restored --yes
```

- `restore-postgres.sh` requires `--yes` (refuses accidental overwrite), verifies the `.sha256` checksum when present, and runs `pg_restore --clean --if-exists --no-owner --no-privileges --single-transaction --exit-on-error`.
- Recommended rollback flow: restore to a new database, verify counts/Flyway history/health, then point `DB_URL` at it. Restoring over the live database can overwrite/lose changes since the backup.
- Schedule backups externally (cron/CI/backup service); no in-app backup scheduler is implemented.

Verified locally with PostgreSQL 18.4: backup of the upgraded clone produced a ~2.65 MB custom dump and checksum; restore into a fresh database passed checksum verification and reproduced 33 tables, 4 Flyway history rows, 33 users, 1 project, 35 issues, 3 notes, 4 attachments and 2,491,700 attachment bytes.

## 7. Release procedure

`.github/workflows/release.yml` is triggered by `v*` tags or manual dispatch:

1. Build and push backend/frontend images to GHCR (`ghcr.io/<owner>/bugtracker-backend:<tag|latest>`, `bugtracker-frontend`).
2. For `v*` tags, create a GitHub release with generated notes.

Status: workflow is implemented but has **not been executed** on GitHub Actions. Before tagging a release:

- Ensure CI is green (backend unit + real PostgreSQL ITs, frontend logic/build, Playwright Chromium E2E, importer PostgreSQL suite, Docker image build + compose smoke).
- Rehearse backup/restore and the migration upgrade on a copy of production data.
- Replace/rotate all secrets and confirm `prod` startup validation passes.
- Tag `vX.Y.Z` and monitor the Release workflow.
- Rollback: redeploy the previous image tag. Migrations are additive; if data rollback is required, restore the pre-release dump into a new database and verify before switching.

## 8. Local verification commands

```powershell
# Backend unit/H2 tests
cd backend
mvn -B -ntp test

# Real PostgreSQL fresh + upgrade ITs (disposable databases; env points at them)
$env:PG_IT_URL='jdbc:postgresql://localhost:5432/mantis_it'
$env:PG_IT_UPGRADE_URL='jdbc:postgresql://localhost:5432/mantis_it_upgrade'
$env:PG_IT_USER='postgres'; $env:PG_IT_PASSWORD='root'
mvn -B -ntp -Ppostgres-it verify

# Frontend logic tests + production build
cd ..\frontend
npm test
npm run build

# Playwright Chromium suite (requires running backend + Postgres + test accounts; see tests/support/user-management.ts)
npx playwright test --project=chromium
```

See [TESTING.md](ai/TESTING.md) for the exact Phase 12 results and what remains unverified (Docker runtime, GitHub Actions execution, importer Python tests locally, non-Chromium final Playwright rerun, PostgreSQL 16 local run).
