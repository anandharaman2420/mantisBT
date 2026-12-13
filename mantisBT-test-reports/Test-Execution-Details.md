# MantisBT E2E Test Execution Report

| Field | Value |
|---|---|
| Project | MantisBT Angular + Spring Boot + PostgreSQL |
| Application URLs | Frontend `http://localhost:4200`, API `http://localhost:8080` |
| Test framework | Playwright 1.66 with TypeScript |
| Browser | Chromium (Desktop Chrome) |
| Execution mode | Headless, `--workers=1`, retries disabled |
| Report generated | 2026-12-13 |
| Result | **29 passed, 5 skipped, 0 failed (34 total)** |

## 1. Reports in this folder

| Report | Folder | Scope | Result |
|---|---|---|---|
| Phase 1 | `Phase-1-Authentication/` | Authentication and session handling | 7 passed |
| Phase 2 | `Phase-2-User-Management/` | User management CRUD, validation, RBAC | 20 passed, 5 skipped |
| Combined | `Combined-Regression/` | Full Chromium regression suite | 29 passed, 5 skipped |

A preview of the combined report is included at `Combined-Regression/report-preview.png`.
The PDF summary is `Test-Summary.pdf` (6 pages).

Open any report by loading its `index.html`, or serve it from the frontend folder:

```powershell
Set-Location D:\Anand\bugTracker\mantisBT-phase2-repo\repo\frontend
npx playwright show-report ..\mantisBT-test-reports\Combined-Regression
```

## 2. Execution commands

```powershell
Set-Location D:\Anand\bugTracker\mantisBT-phase2-repo\repo\frontend
$c = Get-Content "$env:TEMP\opencode\mantis-e2e-creds.json" | ConvertFrom-Json
$env:MANTIS_ADMIN_USERNAME = $c.admin.username
$env:MANTIS_ADMIN_PASSWORD = $c.admin.password
$env:MANTIS_TEST_USERNAME  = $c.reporter.username
$env:MANTIS_TEST_PASSWORD  = $c.reporter.password

# Phase 1 report
$env:PLAYWRIGHT_HTML_OUTPUT_DIR = "D:\Anand\bugTracker\mantisBT-phase2-repo\repo\mantisBT-test-reports\Phase-1-Authentication"
npx playwright test tests/auth.spec.ts --project=chromium --workers=1 --reporter=html --output=test-results/phase1

# Phase 2 report
$env:PLAYWRIGHT_HTML_OUTPUT_DIR = "D:\Anand\bugTracker\mantisBT-phase2-repo\repo\mantisBT-test-reports\Phase-2-User-Management"
npx playwright test tests/users.spec.ts --project=chromium --workers=1 --reporter=html --output=test-results/phase2

# Combined regression report
$env:PLAYWRIGHT_HTML_OUTPUT_DIR = "D:\Anand\bugTracker\mantisBT-phase2-repo\repo\mantisBT-test-reports\Combined-Regression"
npx playwright test --project=chromium --workers=1 --reporter=html --output=test-results/combined
```

## 3. Phase 1 — Authentication (7 passed)

| ID | Scenario | Expected | Result |
|---|---|---|---|
| AUTH-01 | Load login page | Username, password and sign-in controls are visible | Passed |
| AUTH-02 | Empty credentials | Sign-in stays disabled until both fields are populated | Passed |
| AUTH-03 | Valid credentials | Redirect to dashboard with authenticated session | Passed |
| AUTH-04 | Invalid password | Generic invalid-credentials error, no session | Passed |
| AUTH-05 | Invalid username | Same generic error (no user enumeration) | Passed |
| AUTH-06 | Session restore | Reload keeps the authenticated session | Passed |
| AUTH-07 | Logout | Session cleared and protected routes redirect to login | Passed |

Duration of latest Phase 1 run: 11.5 s.

## 4. Phase 2 — User Management (20 passed, 5 skipped)

### Administrator scenarios (15 passed)

| ID | Scenario | Expected | Result |
|---|---|---|---|
| UM-01 | Open user management | `/users` shows the page and embedded create form | Passed |
| UM-02 | List registered users | Table matches API data: username, name, email, level, status, last visit | Passed |
| UM-03 | Create user | Account created, listed, persisted in API, can log in | Passed |
| UM-04 | Duplicate username | HTTP 409 and inline `Username already exists` error | Passed |
| UM-05 | Blank username | Create button disabled for empty/whitespace username | Passed |
| UM-06 | Missing/short password | HTTP 400, password validation message, no account created | Passed |
| UM-07 | Invalid email | HTTP 400, email validation message, no account created | Passed |
| UM-08 | Open edit form | Stored values pre-filled; password left blank | Passed |
| UM-09 | Update user | Name, email and access level updated and persisted after reload | Passed |
| UM-10 | Invalid update | HTTP 400 and stored account remains unchanged | Passed |
| UM-11 | Self demote/disable | HTTP 400 `You cannot disable or demote your own account` | Passed |
| UM-12 | Deactivate | Status becomes `Disabled`; disabled account cannot log in (401) | Passed |
| UM-13 | Reactivate | Status becomes `Active`; account can log in again | Passed |
| UM-14 | Delete | Cancel keeps the account; confirm deletes it | Passed |
| UM-15 | Self delete | Delete button disabled; API returns 400 | Passed |

### Reporter RBAC scenarios (5 passed)

| ID | Scenario | Expected | Result |
|---|---|---|---|
| RBAC-01 | Reporter UI access | No Users nav link; `/users` redirects to dashboard | Passed |
| RBAC-02 | Reporter list API | HTTP 403 `Administrator access required` | Passed |
| RBAC-03 | Reporter create API | HTTP 403, no account created | Passed |
| RBAC-04 | Reporter edit API | HTTP 403, target account unchanged | Passed |
| RBAC-05 | Reporter delete API | HTTP 403, target account still present | Passed |

### Unsupported features (5 skipped, explicit reasons)

| ID | Scenario | Reason |
|---|---|---|
| SKIP-01 | Search users by username | No search input and no query parameters on `GET /api/users` |
| SKIP-02 | Search users by email | No email search control or backend filter |
| SKIP-03 | Empty search state | Depends on the unsupported search feature |
| SKIP-04 | Pagination | Full list returned; no pagination controls |
| SKIP-05 | Duplicate email rejection | Email uniqueness is not enforced by the entity or controller |

Duration of latest Phase 2 run: 30.3 s.

## 5. Combined regression (29 passed, 5 skipped)

Includes Phase 1 (7), Phase 2 (25), and the two template smoke tests in `example.spec.ts` (2).
Duration of latest combined run: 46.8 s.

## 6. Findings and observations

1. **Duplicate email addresses are accepted.** Creating a second account with an existing email returns HTTP 200. This is a product/data-integrity gap; the test is recorded as skipped rather than asserting a nonexistent rule.
2. **No user search, email search, or pagination.** Neither the `/users` page nor `GET /api/users` supports them.
3. **API status codes.** Create, update, and delete return HTTP 200 rather than 201/204. Tests assert actual behavior.
4. **No application defects found** in authentication, CRUD, deactivation/reactivation, deletion confirmation, self-protection, or RBAC.

## 7. Test data and security notes

- Credentials are supplied only through environment variables and are not stored in the repository.
- Dedicated accounts are used: an administrator (access level 90) and a reporter (access level 25). The built-in `administrator` account is not used for destructive operations.
- Every test creates uniquely named `pw-*` accounts. A fixture deletes them after each test, including failed tests. Post-run check confirmed zero leftover test accounts.
- The administrator account is never demoted, disabled, or deleted; those operations are only tested as rejected requests.
- Generated Playwright artifacts and this report folder are excluded from version control via `.gitignore`.

## 8. Limitations

- Only Chromium was executed; Firefox and WebKit projects are configured but were not run.
- Deletion of a user that owns issues/projects was not exercised, so foreign-key/associated-data behavior is untested.
- Admin UI tests reuse an API-issued token in `localStorage`; the real login form is covered by Phase 1 and by the reporter UI RBAC test.
- The suite was run with one worker; parallel execution and load behavior were not evaluated.
- Screenshots/traces are captured only on failure or first retry. All executed tests passed, so no failure attachments are present.
