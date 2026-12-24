import { expect, test } from '@playwright/test';

const API_BASE_URL = (process.env.MANTIS_API_URL ?? 'http://localhost:8080').replace(/\/+$/, '');
const testUsername = process.env.MANTIS_ADMIN_USERNAME?.trim() ?? process.env.MANTIS_TEST_USERNAME?.trim();
const testPassword = process.env.MANTIS_ADMIN_PASSWORD ?? process.env.MANTIS_TEST_PASSWORD;

test.describe('Production readiness browser smoke', () => {
  test('unauthenticated root redirects to the login page', async ({ page }) => {
    await page.goto('/');
    await expect(page).toHaveURL(/\/login$/);
    await expect(page.getByRole('heading', { name: 'Sign in to your account', exact: true })).toBeVisible();
  });

  test('backend health, API contract and correlation id are reachable', async ({ request }) => {
    const health = await request.get(`${API_BASE_URL}/actuator/health`);
    expect(health.status()).toBe(200);
    expect(health.headers()['x-correlation-id']).toBeTruthy();
    expect((await health.json()).status).toBe('UP');

    const openApi = await request.get(`${API_BASE_URL}/v3/api-docs`);
    expect(openApi.status()).toBe(200);
    const contract = await openApi.json();
    expect(contract.openapi).toBeTruthy();
    expect(contract.paths['/api/auth/login']).toBeTruthy();
  });

  test('signed-in user can open the projects page', async ({ page }) => {
    test.skip(!testUsername || !testPassword, 'Set MANTIS_TEST_USERNAME and MANTIS_TEST_PASSWORD for authenticated smoke.');
    await page.goto('/login');
    await page.getByPlaceholder('Enter your username').fill(testUsername!);
    await page.locator('.login-card input[type="password"]').fill(testPassword!);
    await page.getByRole('button', { name: 'Sign in', exact: true }).click();
    await expect(page.getByRole('link', { name: 'Dashboard', exact: true })).toBeVisible();

    await page.goto('/projects');
    await expect(page.getByRole('heading', { name: 'Manage Projects', exact: true })).toBeVisible();
    const projectList = page.getByRole('list', { name: 'Projects' });
    await expect(projectList.getByText('Sample Project').first()).toBeVisible();
  });
});
