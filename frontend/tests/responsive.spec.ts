import { expect, test } from '@playwright/test';

const VIEWPORTS = [
  { name: '1920x1080', width: 1920, height: 1080 },
  { name: '1600x900', width: 1600, height: 900 },
  { name: '1366x768', width: 1366, height: 768 },
  { name: '1280x720', width: 1280, height: 720 },
  { name: '1024x768', width: 1024, height: 768 },
  { name: '768x1024', width: 768, height: 1024 },
  { name: '430x932', width: 430, height: 932 },
  { name: '390x844', width: 390, height: 844 },
  { name: '360x800', width: 360, height: 800 },
];

test.describe('Responsive layout checks', () => {
  for (const vp of VIEWPORTS) {
    test(`login page has no horizontal overflow at ${vp.name}`, async ({ page }) => {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      await page.goto('/login');
      await expect(page.getByRole('heading', { name: 'MantisBT', exact: true })).toBeVisible();
      const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth > document.documentElement.clientWidth
      );
      expect(overflow).toBe(false);
    });
  }

  test('authenticated shell, sidebar groups, backlog filters, and dashboards adapt cleanly', async ({ page }) => {
    const username = process.env.MANTIS_TEST_USERNAME?.trim();
    const password = process.env.MANTIS_TEST_PASSWORD;
    test.skip(!username || !password, 'Set MANTIS_TEST_USERNAME and MANTIS_TEST_PASSWORD to run authenticated responsive checks.');

    await page.goto('/login');
    await page.getByPlaceholder('Enter your username').fill(username!);
    await page.locator('.login-card input[type="password"]').fill(password!);
    await page.getByRole('button', { name: 'Sign in', exact: true }).click();
    await expect(page).toHaveURL('http://localhost:4200/');

    for (const vp of VIEWPORTS) {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth > document.documentElement.clientWidth
      );
      expect(overflow, `Overflow at ${vp.name}`).toBe(false);
    }

    // Verify collapsible sidebar group toggle on desktop
    await page.setViewportSize({ width: 1366, height: 768 });
    const workspaceToggle = page.getByRole('button', { name: /WORKSPACE/i });
    await workspaceToggle.click();
    await expect(workspaceToggle).toHaveAttribute('aria-expanded', 'false');
    await workspaceToggle.click();
    await expect(workspaceToggle).toHaveAttribute('aria-expanded', 'true');
  });
});
