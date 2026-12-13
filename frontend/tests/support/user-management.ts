import { randomUUID } from 'node:crypto';
import { expect, test as base, type APIRequestContext, type Locator, type Page } from '@playwright/test';

/** Direct backend URL: API authorization is verified independently of the Angular proxy. */
export const API_BASE_URL = (process.env.MANTIS_API_URL ?? 'http://localhost:8080').replace(/\/+$/, '');

export interface Credentials {
  username: string;
  password: string;
}

export interface UserView {
  id: number;
  username: string;
  realname: string;
  email: string;
  accessLevel: number;
  enabled: boolean;
  protectedUser: boolean;
  dateCreated: string;
  lastVisit: string | null;
  emailEnabled: boolean;
}

export interface UserPayload {
  username: string;
  realname: string;
  email: string;
  password?: string;
  accessLevel: number;
  enabled: boolean;
}

export interface Session {
  token: string;
  user: UserView;
}

export function adminCredentials(): Credentials | null {
  const username = process.env.MANTIS_ADMIN_USERNAME?.trim();
  const password = process.env.MANTIS_ADMIN_PASSWORD;
  return username && password ? { username, password } : null;
}

export function reporterCredentials(): Credentials | null {
  const username = process.env.MANTIS_TEST_USERNAME?.trim();
  const password = process.env.MANTIS_TEST_PASSWORD;
  return username && password ? { username, password } : null;
}

export function authHeaders(token: string): Record<string, string> {
  return { Authorization: `Bearer ${token}` };
}

export async function apiLogin(request: APIRequestContext, credentials: Credentials) {
  const response = await request.post(`${API_BASE_URL}/api/auth/login`, { data: credentials });
  const body = await response.json().catch(() => null);
  return {
    status: response.status(),
    body,
    token: body?.token as string | undefined,
    user: body?.user as UserView | undefined,
  };
}

/** A unique account for one test. Usernames are safe for the UI's free-text fields. */
export function uniqueUser(prefix: string): UserPayload {
  const suffix = `${Date.now().toString(36)}-${randomUUID().slice(0, 8)}`;
  const username = `pw-${prefix}-${suffix}`.toLowerCase();
  return {
    username,
    realname: `Playwright ${prefix} ${suffix}`,
    email: `${username}@example.test`,
    password: `Pw-${randomUUID()}!9`,
    accessLevel: 25,
    enabled: true,
  };
}

export async function listUsers(request: APIRequestContext, token: string): Promise<UserView[]> {
  const response = await request.get(`${API_BASE_URL}/api/users`, { headers: authHeaders(token) });
  expect(response.status()).toBe(200);
  return response.json() as Promise<UserView[]>;
}

export async function createUserViaApi(request: APIRequestContext, token: string, payload: UserPayload): Promise<UserView> {
  const response = await request.post(`${API_BASE_URL}/api/users`, { headers: authHeaders(token), data: payload });
  expect(response.status()).toBe(200);
  return response.json() as Promise<UserView>;
}

export async function updateUserViaApi(
  request: APIRequestContext,
  token: string,
  id: number,
  payload: UserPayload,
): Promise<UserView> {
  const response = await request.put(`${API_BASE_URL}/api/users/${id}`, { headers: authHeaders(token), data: payload });
  expect(response.status()).toBe(200);
  return response.json() as Promise<UserView>;
}

export async function deleteUserViaApi(request: APIRequestContext, token: string, id: number): Promise<number> {
  const response = await request.delete(`${API_BASE_URL}/api/users/${id}`, { headers: authHeaders(token) });
  return response.status();
}

export async function signInViaUi(page: Page, credentials: Credentials): Promise<void> {
  await page.goto('/login');
  await page.getByPlaceholder('Enter your username').fill(credentials.username);
  await page.locator('.login-card input[type="password"]').fill(credentials.password);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByRole('link', { name: 'Dashboard', exact: true })).toBeVisible();
}

/** Reuses a real API login (one per test) instead of repeating the login form on every scenario. */
export async function openUsersPage(page: Page, token: string, expectedUsername: string): Promise<void> {
  await page.addInitScript((value: string) => {
    window.localStorage.setItem('mantis.token', value);
  }, token);
  await page.goto('/users');
  await expect(page.getByRole('heading', { name: 'Manage Users', exact: true })).toBeVisible();
  await expect(userRow(page, expectedUsername)).toBeVisible();
}

export function userRow(page: Page, username: string): Locator {
  const usernameCell = page.locator('strong.user-username').filter({ hasText: new RegExp(`^${escapeRegExp(username)}$`) });
  return page.getByRole('row').filter({ has: usernameCell });
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

export function usersForm(page: Page) {
  return {
    panel: page.locator('.user-form-panel'),
    username: page.getByPlaceholder('johndoe'),
    realname: page.getByPlaceholder('John Doe'),
    email: page.getByPlaceholder('john@example.com'),
    password: page.locator('.user-form-panel input[type="password"]'),
    accessLevel: page.locator('.user-form-panel').getByRole('combobox'),
    enabled: page.getByRole('checkbox', { name: 'Account Enabled' }),
    create: page.getByRole('button', { name: 'Create User', exact: true }),
    update: page.getByRole('button', { name: 'Update User', exact: true }),
    cancel: page.getByRole('button', { name: 'Cancel', exact: true }),
  };
}

export async function fillUserForm(
  page: Page,
  payload: Pick<UserPayload, 'username' | 'realname' | 'email'> & { password?: string; enabled?: boolean },
  accessLevelLabel = 'reporter',
): Promise<void> {
  const form = usersForm(page);
  await form.username.fill(payload.username);
  await form.realname.fill(payload.realname);
  await form.email.fill(payload.email);
  if (payload.password !== undefined) await form.password.fill(payload.password);
  await form.accessLevel.selectOption({ label: accessLevelLabel });
  if (payload.enabled === false) await form.enabled.uncheck();
  else await form.enabled.check();
}

export async function expectSelectedAccessLevel(page: Page, label: string): Promise<void> {
  await expect(usersForm(page).accessLevel.locator('option:checked')).toHaveText(label);
}

type Fixtures = {
  adminSession: Session | null;
  reporterSession: Session | null;
  /** IDs created by the test; always removed after the test, even when it fails. */
  createdUserIds: number[];
};

export const test = base.extend<Fixtures>({
  adminSession: async ({ request }, use) => {
    const credentials = adminCredentials();
    if (!credentials) {
      await use(null);
      return;
    }
    const result = await apiLogin(request, credentials);
    if (result.status !== 200 || !result.token || !result.user) {
      throw new Error(`Admin API login failed with HTTP ${result.status}: ${JSON.stringify(result.body)}`);
    }
    await use({ token: result.token, user: result.user });
  },

  reporterSession: async ({ request }, use) => {
    const credentials = reporterCredentials();
    if (!credentials) {
      await use(null);
      return;
    }
    const result = await apiLogin(request, credentials);
    if (result.status !== 200 || !result.token || !result.user) {
      throw new Error(`Reporter API login failed with HTTP ${result.status}: ${JSON.stringify(result.body)}`);
    }
    await use({ token: result.token, user: result.user });
  },

  createdUserIds: async ({ request, adminSession }, use) => {
    const ids: number[] = [];
    await use(ids);
    if (!adminSession) return;
    for (const id of ids) {
      const status = await deleteUserViaApi(request, adminSession.token, id);
      if (status !== 200 && status !== 404) {
        throw new Error(`Failed to clean up test user ${id}: HTTP ${status}`);
      }
    }
  },
});

export { expect };
