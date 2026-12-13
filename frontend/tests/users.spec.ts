import {
  API_BASE_URL,
  expect,
  test,
  apiLogin,
  authHeaders,
  createUserViaApi,
  expectSelectedAccessLevel,
  fillUserForm,
  listUsers,
  openUsersPage,
  reporterCredentials,
  signInViaUi,
  uniqueUser,
  userRow,
  usersForm,
  type UserView,
} from './support/user-management';

test.describe('User management (administrator)', () => {
  test.beforeEach(({ adminSession }) => {
    test.skip(!adminSession, 'Set MANTIS_ADMIN_USERNAME and MANTIS_ADMIN_PASSWORD for administrator scenarios.');
  });

  test('opens the user management page and shows the create-user form', async ({ page, adminSession }) => {
    await openUsersPage(page, adminSession!.token, adminSession!.user.username);

    await expect(page.getByRole('heading', { name: 'Manage Users', exact: true })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Create New User', exact: true })).toBeVisible();

    const form = usersForm(page);
    await expect(form.username).toBeVisible();
    await expect(form.realname).toBeVisible();
    await expect(form.email).toBeVisible();
    await expect(form.password).toBeVisible();
    await expect(form.accessLevel).toBeVisible();
    await expect(form.enabled).toBeChecked();
    await expect(form.create).toBeVisible();
  });

  test('shows existing users with accurate account details', async ({ page, request, adminSession }) => {
    const users = await listUsers(request, adminSession!.token);
    expect(users.length).toBeGreaterThan(0);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);

    const renderedRows = page.getByRole('table').getByRole('row');
    const renderedCount = await renderedRows.count();
    expect(renderedCount).toBeGreaterThan(1);
    await expect(page.getByRole('heading', { name: `Registered Accounts (${renderedCount - 1})` })).toBeVisible();

    const currentAdmin = users.find(user => user.username === adminSession!.user.username)!;
    const adminRow = userRow(page, currentAdmin.username);
    await expect(adminRow.getByRole('cell').nth(1)).toHaveText(currentAdmin.realname || '–');
    await expect(adminRow.getByRole('cell').nth(2)).toHaveText(currentAdmin.email || '–');
    await expect(adminRow.getByRole('cell').nth(3)).toHaveText(accessLabel(currentAdmin.accessLevel));
    await expect(adminRow.getByRole('cell').nth(4)).toHaveText('Active');

    // A stable, pre-existing account (test-created accounts use the pw- prefix).
    const other = users.find(user => user.id !== currentAdmin.id && !user.username.startsWith('pw-'))!;
    expect(other).toBeTruthy();
    const otherRow = userRow(page, other.username);
    await expect(otherRow.getByRole('cell').nth(1)).toHaveText(other.realname || '–');
    await expect(otherRow.getByRole('cell').nth(2)).toHaveText(other.email || '–');
    await expect(otherRow.getByRole('cell').nth(3)).toHaveText(accessLabel(other.accessLevel));
    await expect(otherRow.getByRole('cell').nth(4)).toHaveText(other.enabled ? 'Active' : 'Disabled');
    if (other.lastVisit) {
      await expect(otherRow.getByRole('cell').nth(5)).toHaveText(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/);
    } else {
      await expect(otherRow.getByRole('cell').nth(5)).toHaveText('Never');
    }
  });

  test('creates a user with valid information and lists the account', async ({ page, request, adminSession, createdUserIds }) => {
    const user = uniqueUser('create');
    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    await fillUserForm(page, user, 'developer');

    const responsePromise = page.waitForResponse(
      response => response.url().endsWith('/api/users') && response.request().method() === 'POST',
    );
    await usersForm(page).create.click();
    const response = await responsePromise;
    expect(response.status()).toBe(200);
    const created = (await response.json()) as UserView;
    createdUserIds.push(created.id);

    const row = userRow(page, user.username);
    await expect(row).toBeVisible();
    await expect(row.getByRole('cell').nth(1)).toHaveText(user.realname);
    await expect(row.getByRole('cell').nth(2)).toHaveText(user.email);
    await expect(row.getByRole('cell').nth(3)).toHaveText('developer');
    await expect(row.getByRole('cell').nth(4)).toHaveText('Active');
    await expect(row.getByRole('cell').nth(5)).toHaveText('Never');

    const users = await listUsers(request, adminSession!.token);
    expect(users.find(candidate => candidate.id === created.id)).toMatchObject({
      username: user.username,
      realname: user.realname,
      email: user.email,
      accessLevel: 55,
      enabled: true,
    });

    const login = await apiLogin(request, { username: user.username, password: user.password! });
    expect(login.status).toBe(200);
  });

  test('rejects a duplicate username', async ({ page, request, adminSession, createdUserIds }) => {
    const existing = uniqueUser('dup');
    const created = await createUserViaApi(request, adminSession!.token, existing);
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    const duplicate = uniqueUser('dup2');
    duplicate.username = existing.username;
    await fillUserForm(page, duplicate);

    const responsePromise = page.waitForResponse(
      response => response.url().endsWith('/api/users') && response.request().method() === 'POST',
    );
    await usersForm(page).create.click();

    expect((await responsePromise).status()).toBe(409);
    await expect(page.getByText('Username already exists', { exact: true })).toBeVisible();
    await expect(userRow(page, existing.username)).toHaveCount(1);
  });

  test('disables user creation until a non-blank username is entered', async ({ page, adminSession }) => {
    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    const form = usersForm(page);

    await expect(form.create).toBeDisabled();
    await form.username.fill('   ');
    await expect(form.create).toBeDisabled();
    await form.username.fill('pw-validation-user');
    await expect(form.create).toBeEnabled();
  });

  test('rejects a missing or too-short password', async ({ page, request, adminSession }) => {
    const user = uniqueUser('password');
    await openUsersPage(page, adminSession!.token, adminSession!.user.username);

    await fillUserForm(page, { ...user, password: '' });
    let responsePromise = page.waitForResponse(
      response => response.url().endsWith('/api/users') && response.request().method() === 'POST',
    );
    await usersForm(page).create.click();
    expect((await responsePromise).status()).toBe(400);
    await expect(page.getByText('Password must be at least 6 characters', { exact: true })).toBeVisible();

    await usersForm(page).password.fill('12345');
    responsePromise = page.waitForResponse(
      response => response.url().endsWith('/api/users') && response.request().method() === 'POST',
    );
    await usersForm(page).create.click();
    expect((await responsePromise).status()).toBe(400);
    await expect(page.getByText('Password must be at least 6 characters', { exact: true })).toBeVisible();

    const users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.username === user.username)).toBe(false);
  });

  test('rejects an invalid email address', async ({ page, request, adminSession }) => {
    const user = uniqueUser('bad-email');
    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    await fillUserForm(page, { ...user, email: 'not-an-email' });

    const responsePromise = page.waitForResponse(
      response => response.url().endsWith('/api/users') && response.request().method() === 'POST',
    );
    await usersForm(page).create.click();

    expect((await responsePromise).status()).toBe(400);
    await expect(page.getByText('email: must be a well-formed email address', { exact: true })).toBeVisible();

    const users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.username === user.username)).toBe(false);
  });

  test('opens an existing user in the edit form with the stored values', async ({ page, request, adminSession, createdUserIds }) => {
    const user = uniqueUser('edit-open');
    const created = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    await userRow(page, user.username).getByRole('button', { name: 'Edit', exact: true }).click();

    await expect(page.getByRole('heading', { name: `Edit User: ${user.username}`, exact: true })).toBeVisible();
    const form = usersForm(page);
    await expect(form.username).toHaveValue(user.username);
    await expect(form.realname).toHaveValue(user.realname);
    await expect(form.email).toHaveValue(user.email);
    await expect(form.password).toHaveValue('');
    await expectSelectedAccessLevel(page, 'reporter');
    await expect(form.enabled).toBeChecked();
    await expect(form.update).toBeVisible();
    await expect(form.cancel).toBeVisible();
  });

  test('updates the real name, email and access level and persists after reload', async ({
    page,
    request,
    adminSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('edit');
    const created = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    await userRow(page, user.username).getByRole('button', { name: 'Edit', exact: true }).click();

    const updated = {
      ...user,
      realname: `${user.realname} Updated`,
      email: `updated-${user.email}`,
    };
    await usersForm(page).realname.fill(updated.realname);
    await usersForm(page).email.fill(updated.email);
    await usersForm(page).accessLevel.selectOption({ label: 'manager' });

    const responsePromise = page.waitForResponse(
      response => response.url().endsWith(`/api/users/${created.id}`) && response.request().method() === 'PUT',
    );
    await usersForm(page).update.click();
    expect((await responsePromise).status()).toBe(200);

    let row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(1)).toHaveText(updated.realname);
    await expect(row.getByRole('cell').nth(2)).toHaveText(updated.email);
    await expect(row.getByRole('cell').nth(3)).toHaveText('manager');

    await page.reload();
    await expect(userRow(page, adminSession!.user.username)).toBeVisible();
    row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(1)).toHaveText(updated.realname);
    await expect(row.getByRole('cell').nth(2)).toHaveText(updated.email);
    await expect(row.getByRole('cell').nth(3)).toHaveText('manager');

    const persisted = (await listUsers(request, adminSession!.token)).find(candidate => candidate.id === created.id);
    expect(persisted).toMatchObject({
      realname: updated.realname,
      email: updated.email,
      accessLevel: 70,
    });
  });

  test('rejects invalid updates without changing the stored account', async ({
    page,
    request,
    adminSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('edit-invalid');
    const created = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    await userRow(page, user.username).getByRole('button', { name: 'Edit', exact: true }).click();

    await usersForm(page).email.fill('not-an-email');
    let responsePromise = page.waitForResponse(
      response => response.url().endsWith(`/api/users/${created.id}`) && response.request().method() === 'PUT',
    );
    await usersForm(page).update.click();
    expect((await responsePromise).status()).toBe(400);
    await expect(page.getByText('email: must be a well-formed email address', { exact: true })).toBeVisible();

    await usersForm(page).email.fill(user.email);
    await usersForm(page).password.fill('12345');
    responsePromise = page.waitForResponse(
      response => response.url().endsWith(`/api/users/${created.id}`) && response.request().method() === 'PUT',
    );
    await usersForm(page).update.click();
    expect((await responsePromise).status()).toBe(400);
    await expect(page.getByText('Password must be at least 6 characters', { exact: true })).toBeVisible();

    await page.reload();
    const row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(1)).toHaveText(user.realname);
    await expect(row.getByRole('cell').nth(2)).toHaveText(user.email);
    await expect(row.getByRole('cell').nth(3)).toHaveText('reporter');

    const persisted = (await listUsers(request, adminSession!.token)).find(candidate => candidate.id === created.id);
    expect(persisted).toMatchObject({
      realname: user.realname,
      email: user.email,
      accessLevel: 25,
    });
  });

  test('rejects demoting or disabling the signed-in administrator', async ({ request, adminSession }) => {
    const ownAccount = adminSession!.user;
    const basePayload = {
      username: ownAccount.username,
      realname: ownAccount.realname,
      email: ownAccount.email,
    };

    const demote = await request.put(`${API_BASE_URL}/api/users/${ownAccount.id}`, {
      headers: authHeaders(adminSession!.token),
      data: { ...basePayload, accessLevel: 25, enabled: true },
    });
    expect(demote.status()).toBe(400);
    expect(await demote.json()).toMatchObject({ message: 'You cannot disable or demote your own account' });

    const disable = await request.put(`${API_BASE_URL}/api/users/${ownAccount.id}`, {
      headers: authHeaders(adminSession!.token),
      data: { ...basePayload, accessLevel: 90, enabled: false },
    });
    expect(disable.status()).toBe(400);
    expect(await disable.json()).toMatchObject({ message: 'You cannot disable or demote your own account' });

    const persisted = (await listUsers(request, adminSession!.token)).find(
      candidate => candidate.id === ownAccount.id,
    );
    expect(persisted).toMatchObject({ accessLevel: 90, enabled: true });
  });

  test('deactivates a user and blocks that account from signing in', async ({
    page,
    request,
    adminSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('deactivate');
    const created = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    let row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(4)).toHaveText('Active');

    await row.getByRole('button', { name: 'Edit', exact: true }).click();
    await usersForm(page).enabled.uncheck();
    const responsePromise = page.waitForResponse(
      response => response.url().endsWith(`/api/users/${created.id}`) && response.request().method() === 'PUT',
    );
    await usersForm(page).update.click();
    expect((await responsePromise).status()).toBe(200);

    row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(4)).toHaveText('Disabled');

    const persisted = (await listUsers(request, adminSession!.token)).find(candidate => candidate.id === created.id);
    expect(persisted).toMatchObject({ enabled: false });

    const login = await apiLogin(request, { username: user.username, password: user.password! });
    expect(login.status).toBe(401);
    expect(login.body).toMatchObject({ message: 'Invalid username or password' });
  });

  test('reactivates a disabled user and allows that account to sign in again', async ({
    page,
    request,
    adminSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('reactivate');
    const created = await createUserViaApi(request, adminSession!.token, { ...user, enabled: false });
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    let row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(4)).toHaveText('Disabled');

    await row.getByRole('button', { name: 'Edit', exact: true }).click();
    await usersForm(page).enabled.check();
    const responsePromise = page.waitForResponse(
      response => response.url().endsWith(`/api/users/${created.id}`) && response.request().method() === 'PUT',
    );
    await usersForm(page).update.click();
    expect((await responsePromise).status()).toBe(200);

    row = userRow(page, user.username);
    await expect(row.getByRole('cell').nth(4)).toHaveText('Active');

    const persisted = (await listUsers(request, adminSession!.token)).find(candidate => candidate.id === created.id);
    expect(persisted).toMatchObject({ enabled: true });

    const login = await apiLogin(request, { username: user.username, password: user.password! });
    expect(login.status).toBe(200);
  });

  test('deletes a user only after the confirmation is accepted', async ({
    page,
    request,
    adminSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('delete');
    const created = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(created.id);

    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    const row = userRow(page, user.username);
    await expect(row).toBeVisible();

    const dialogPromise = page.waitForEvent('dialog');
    page.once('dialog', confirmation => confirmation.dismiss());
    await row.getByRole('button', { name: 'Delete', exact: true }).click();
    const dialog = await dialogPromise;
    expect(dialog.message()).toContain(`Delete user ${user.username}?`);

    await expect(row).toBeVisible();
    let users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.id === created.id)).toBe(true);

    page.once('dialog', confirmation => confirmation.accept());
    const responsePromise = page.waitForResponse(
      response => response.url().endsWith(`/api/users/${created.id}`) && response.request().method() === 'DELETE',
    );
    await row.getByRole('button', { name: 'Delete', exact: true }).click();
    expect((await responsePromise).status()).toBe(200);

    await expect(userRow(page, user.username)).toHaveCount(0);
    users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.id === created.id)).toBe(false);
  });

  test('does not allow the signed-in administrator to be deleted', async ({ page, request, adminSession }) => {
    await openUsersPage(page, adminSession!.token, adminSession!.user.username);
    const ownRow = userRow(page, adminSession!.user.username);
    await expect(ownRow.getByRole('button', { name: 'Delete', exact: true })).toBeDisabled();

    const response = await request.delete(`${API_BASE_URL}/api/users/${adminSession!.user.id}`, {
      headers: authHeaders(adminSession!.token),
    });
    expect(response.status()).toBe(400);
    expect(await response.json()).toMatchObject({ message: 'You cannot delete your own account' });

    const users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.id === adminSession!.user.id)).toBe(true);
  });
});

test.describe('Role-based access control (reporter)', () => {
  test.beforeEach(({ adminSession, reporterSession }) => {
    test.skip(
      !adminSession || !reporterSession,
      'Set MANTIS_ADMIN_USERNAME/MANTIS_ADMIN_PASSWORD and MANTIS_TEST_USERNAME/MANTIS_TEST_PASSWORD for reporter scenarios.',
    );
  });

  test('reporter cannot see or open administrator user management', async ({ page, reporterSession }) => {
    await signInViaUi(page, reporterCredentials()!);

    await expect(page.getByRole('link', { name: 'Users', exact: true })).toHaveCount(0);

    await page.goto('/users');
    await expect(page.getByRole('link', { name: 'Dashboard', exact: true })).toBeVisible();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByRole('heading', { name: 'Manage Users', exact: true })).toHaveCount(0);
    expect(reporterSession!.user.accessLevel).toBeLessThan(90);
  });

  test('reporter cannot list users through the protected API', async ({ request, reporterSession }) => {
    const response = await request.get(`${API_BASE_URL}/api/users`, {
      headers: authHeaders(reporterSession!.token),
    });
    expect(response.status()).toBe(403);
    expect(await response.json()).toMatchObject({ message: 'Administrator access required' });
  });

  test('reporter cannot create users through the protected API', async ({ request, adminSession, reporterSession }) => {
    const user = uniqueUser('rbac-create');
    const response = await request.post(`${API_BASE_URL}/api/users`, {
      headers: authHeaders(reporterSession!.token),
      data: user,
    });
    expect(response.status()).toBe(403);
    expect(await response.json()).toMatchObject({ message: 'Administrator access required' });

    const users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.username === user.username)).toBe(false);
  });

  test('reporter cannot edit other users through the protected API', async ({
    request,
    adminSession,
    reporterSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('rbac-edit');
    const target = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(target.id);

    const response = await request.put(`${API_BASE_URL}/api/users/${target.id}`, {
      headers: authHeaders(reporterSession!.token),
      data: { ...user, realname: 'Reported by reporter', accessLevel: 90, enabled: false },
    });
    expect(response.status()).toBe(403);
    expect(await response.json()).toMatchObject({ message: 'Administrator access required' });

    const persisted = (await listUsers(request, adminSession!.token)).find(candidate => candidate.id === target.id);
    expect(persisted).toMatchObject({
      realname: user.realname,
      accessLevel: 25,
      enabled: true,
    });
  });

  test('reporter cannot delete users through the protected API', async ({
    request,
    adminSession,
    reporterSession,
    createdUserIds,
  }) => {
    const user = uniqueUser('rbac-delete');
    const target = await createUserViaApi(request, adminSession!.token, user);
    createdUserIds.push(target.id);

    const response = await request.delete(`${API_BASE_URL}/api/users/${target.id}`, {
      headers: authHeaders(reporterSession!.token),
    });
    expect(response.status()).toBe(403);
    expect(await response.json()).toMatchObject({ message: 'Administrator access required' });

    const users = await listUsers(request, adminSession!.token);
    expect(users.some(candidate => candidate.id === target.id)).toBe(true);
  });
});

test.describe('Unsupported by the existing application', () => {
  test('searches users by username', async () => {
    test.skip(true, 'The /users page has no search input and GET /api/users accepts no query parameters.');
  });

  test('searches users by email', async () => {
    test.skip(true, 'There is no email search control or backend filter.');
  });

  test('handles empty search results', async () => {
    test.skip(true, 'Empty-result handling depends on the unsupported user search feature.');
  });

  test('paginates the user list', async () => {
    test.skip(true, 'GET /api/users returns the full list and the table has no pagination controls.');
  });

  test('rejects duplicate email addresses', async () => {
    test.skip(true, 'Email uniqueness is not enforced by the User entity or UserController.');
  });
});

function accessLabel(level: number): string {
  const labels: Record<number, string> = {
    10: 'viewer',
    25: 'reporter',
    40: 'updater',
    55: 'developer',
    70: 'manager',
    90: 'administrator',
  };
  return labels[level] ?? String(level);
}
