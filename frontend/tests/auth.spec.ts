import { randomUUID } from 'node:crypto';
import { expect, test, type Page } from '@playwright/test';

const testUsername = process.env.MANTIS_TEST_USERNAME?.trim();
const testPassword = process.env.MANTIS_TEST_PASSWORD;

async function signIn(page: Page, username: string, password: string) {
  await page.goto('/login');
  await page.getByPlaceholder('Enter your username').fill(username);
  await page.locator('.login-card input[type="password"]').fill(password);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
}

async function expectAuthenticatedDashboard(page: Page, username: string) {
  await expect(page).toHaveURL('http://localhost:4200/');
  await expect(page.getByRole('link', { name: 'Dashboard', exact: true })).toBeVisible();
  await expect(page.getByRole('button').filter({ hasText: username })).toBeVisible();
}

function configuredCredentials() {
  if (!testUsername || !testPassword) {
    test.skip(true, 'Set MANTIS_TEST_USERNAME and MANTIS_TEST_PASSWORD for authenticated scenarios.');
    return null;
  }

  return { username: testUsername, password: testPassword };
}

function isLoginRequest(response: { url(): string; request(): { method(): string } }) {
  return response.url().endsWith('/api/auth/login') && response.request().method() === 'POST';
}

test.describe('MantisBT authentication', () => {
  // Keep login attempts ordered and prevent CI retries from accumulating against the test account.
  test.describe.configure({ mode: 'serial', retries: 0 });

  test('loads the login page and expected fields', async ({ page }) => {
    await page.goto('/login');

    await expect(page.getByRole('heading', { name: 'MantisBT', exact: true })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Sign in to your account', exact: true })).toBeVisible();
    await expect(page.getByPlaceholder('Enter your username')).toBeVisible();
    await expect(page.locator('.login-card input[type="password"]')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Sign in', exact: true })).toBeVisible();
  });

  test('keeps sign-in disabled until both credentials are entered', async ({ page }) => {
    await page.goto('/login');
    const username = page.getByPlaceholder('Enter your username');
    const password = page.locator('.login-card input[type="password"]');
    const signInButton = page.getByRole('button', { name: 'Sign in', exact: true });

    await expect(signInButton).toBeDisabled();
    await username.fill('test-user');
    await expect(signInButton).toBeDisabled();
    await password.fill('non-empty-test-value');
    await expect(signInButton).toBeEnabled();
    await password.clear();
    await expect(signInButton).toBeDisabled();
  });

  test('accepts valid credentials and navigates to the dashboard', async ({ page }) => {
    const credentials = configuredCredentials();
    if (!credentials) return;

    const responsePromise = page.waitForResponse(isLoginRequest);
    await signIn(page, credentials.username, credentials.password);

    expect((await responsePromise).status()).toBe(200);
    await expectAuthenticatedDashboard(page, credentials.username);
  });

  test('shows a generic error for an invalid password', async ({ page, browserName }) => {
    test.skip(browserName !== 'chromium', 'One wrong-password request per run avoids the account lockout threshold.');
    const credentials = configuredCredentials();
    if (!credentials) return;

    const responsePromise = page.waitForResponse(isLoginRequest);
    await signIn(page, credentials.username, `${credentials.password}__invalid__`);

    expect((await responsePromise).status()).toBe(401);
    await expect(page.getByText('Invalid username or password', { exact: true })).toBeVisible();
    await expect(page).toHaveURL(/\/login$/);
  });

  test('shows the same generic error for an invalid username', async ({ page }) => {
    const responsePromise = page.waitForResponse(isLoginRequest);
    await signIn(page, `invalid-${randomUUID()}`, 'synthetic-invalid-password');

    expect((await responsePromise).status()).toBe(401);
    await expect(page.getByText('Invalid username or password', { exact: true })).toBeVisible();
    await expect(page).toHaveURL(/\/login$/);
  });

  test('restores the authenticated session after a page reload', async ({ page }) => {
    const credentials = configuredCredentials();
    if (!credentials) return;

    await signIn(page, credentials.username, credentials.password);
    await expectAuthenticatedDashboard(page, credentials.username);
    await page.reload();
    await expectAuthenticatedDashboard(page, credentials.username);
  });

  test('logs out and redirects protected routes to login', async ({ page }) => {
    const credentials = configuredCredentials();
    if (!credentials) return;

    await signIn(page, credentials.username, credentials.password);
    await expectAuthenticatedDashboard(page, credentials.username);

    await page.getByRole('button').filter({ hasText: credentials.username }).click();
    await page.getByRole('button', { name: 'Sign out', exact: true }).click();
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { name: 'Sign in to your account', exact: true })).toBeVisible();
    await expect(page.evaluate(() => localStorage.getItem('mantis.token'))).resolves.toBeNull();

    await page.goto('/projects');
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { name: 'Sign in to your account', exact: true })).toBeVisible();
  });
});
