import { expect, test } from '@playwright/test';

import { accessToken, mockApi, profile } from './api';

/** Stands in for Google's script: solved as soon as it is shown. */
const RECAPTCHA = `window.grecaptcha = {
  render: (node, options) => { setTimeout(() => options.callback('solved'), 0); return 0; },
  reset: () => {}, getResponse: () => 'solved',
};
const name = new URL(document.currentScript.src).searchParams.get('onload');
window[name] && window[name]();`;

test.beforeEach(async ({ page }) => {
  page.recaptcha = () => page.route(/recaptcha\/api\.js/, (route) =>
    route.fulfill({ contentType: 'text/javascript', body: RECAPTCHA }));
});

async function submit(page) {
  await page.goto('/auth/login');
  await page.getByLabel('Email').fill('ann@example.com');
  await page.locator('input[type=password]').fill('String1234');
  await page.locator('form button[type=submit]').click();
}

test('logs in and stays logged in', async ({ page }) => {
  const token = await accessToken();
  const api = await mockApi(page, {
    'POST /api/auth/login': () => ({ accessToken: token }),
    'GET /api/auth/profile': profile,
  });
  await page.recaptcha();
  await submit(page);

  await expect(page).toHaveURL('/');
  expect(api.sent('POST /api/auth/login')[0].body).toMatchObject({ email: 'ann@example.com', password: 'String1234' });
  await page.goto('/bidder/profile');
  await expect(page).toHaveURL('/bidder/profile');
});

test('shows why a login was refused', async ({ page }) => {
  await mockApi(page, { 'POST /api/auth/login': () => [401, 'Invalid email or password'] });
  await page.recaptcha();
  await submit(page);
  await expect(page.getByText('Invalid email or password')).toBeVisible();
  await expect(page).toHaveURL('/auth/login');
});
