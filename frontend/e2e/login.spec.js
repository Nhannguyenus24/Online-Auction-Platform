import { expect, test } from '@playwright/test';

import { accessToken, logIn, mockApi, profile, violations } from './api';

test.afterEach(() => expect(violations.splice(0)).toEqual([]));

/** Stands in for Google's script: solved as soon as it is shown. Like the real one, it is ready after its load event. */
const RECAPTCHA = `const { onload } = Object.fromEntries(new URL(document.currentScript.src).searchParams);
document.currentScript.addEventListener('load', () => setTimeout(() => {
  window.grecaptcha = {
    render: (node, options) => {
      setTimeout(() => { options.callback('solved'); node.textContent = 'Captcha solved'; }, 0);
      return 0;
    },
    reset: () => {}, getResponse: () => 'solved',
  };
  window[onload]();
}, 0));`;

test.beforeEach(async ({ page }) => {
  page.recaptcha = () => page.route(/recaptcha\/api\.js/, (route) =>
    route.fulfill({ contentType: 'text/javascript', body: RECAPTCHA }));
});

async function submit(page) {
  await page.goto('/auth/login');
  await expect(page.getByText('Captcha solved')).toBeVisible();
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
  expect(api.sent('POST /api/auth/login')[0].body).toMatchObject({
    email: 'ann@example.com', password: 'String1234', recaptchaToken: 'solved',
  });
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

test('asks for a code when the account has two-step login', async ({ page }) => {
  const token = await accessToken();
  const api = await mockApi(page, {
    'POST /api/auth/login': (request) => {
      const code = request.postDataJSON().mfaCode;
      if (!code) return { mfaRequired: true };
      return code === '123456' ? { accessToken: token } : [401, 'The code is wrong or was already used'];
    },
    'GET /api/auth/profile': profile,
  });
  await page.recaptcha();
  await submit(page);

  await page.getByLabel('Code').fill('000000');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByText('The code is wrong')).toBeVisible();
  await page.getByLabel('Code').fill('123456');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL('/');
  expect(api.sent('POST /api/auth/login').at(-1).body).toMatchObject({ email: 'ann@example.com', password: 'String1234' });
});

test('turns on two-step login', async ({ page }) => {
  await logIn(page);
  await mockApi(page, {
    'GET /api/auth/profile': profile,
    'GET /api/auth/mfa': () => ({ enabled: false }),
    'POST /api/auth/mfa/setup': (request) =>
      request.postDataJSON().password === 'right' ? { secret: 'ABCDEFGH', uri: 'otpauth://totp/x?secret=ABCDEFGH' } : [400, 'The password is wrong'],
    'POST /api/auth/mfa/enable': () => ({ recoveryCodes: ['AAAA-BBBB-CCCC-DDDD'] }),
  });
  await page.goto('/security');
  await page.getByLabel('Your password').fill('wrong');
  await page.getByRole('button', { name: 'Set up' }).click();
  await expect(page.getByText('The password is wrong')).toBeVisible();
  await page.getByLabel('Your password').fill('right');
  await page.getByRole('button', { name: 'Set up' }).click();

  await expect(page.locator('svg title', { hasText: 'QR code' })).toBeAttached();
  await expect(page.getByText('ABCDEFGH')).toBeVisible();
  await page.getByLabel('Code').fill('123456');
  await page.getByRole('button', { name: 'Turn on' }).click();
  await expect(page.getByText('AAAA-BBBB-CCCC-DDDD')).toBeVisible();
  await page.getByRole('button', { name: /log in again/ }).click();
  await expect(page).toHaveURL('/auth/login');
});

test('sends an admin without two-step login to its settings', async ({ page }) => {
  await logIn(page);
  await mockApi(page, {
    'GET /api/auth/profile': () => ({ profile: { ...profile().profile, role: 'admin' } }),
    'GET /api/auth/mfa': () => ({ enabled: false }),
    'GET /api/admin/suspicious-bidders': () => [403, 'Your account needs two-step login for this', { mfaMissing: true }],
  });
  await page.goto('/admin/suspicious-bidders');
  await expect(page).toHaveURL('/security?required');
  await expect(page.getByText('Please turn it on.')).toBeVisible();
});

for (const [answer, loggedOut] of [[503, false], [401, true]]) {
  test(`${loggedOut ? 'ends' : 'keeps'} the session when the refresh answers ${answer}`, async ({ page }) => {
    await logIn(page);
    await mockApi(page, {
      'GET /api/auth/profile': () => [401, 'Expired'],
      'POST /api/auth/refresh': () => [answer, 'Token refresh failed'],
    });
    const refreshed = page.waitForResponse(/auth\/refresh/);
    await page.goto('/');
    await refreshed;
    if (loggedOut) {
      await expect(page).toHaveURL(/\/auth\/login/);
    } else {
      await page.waitForLoadState('networkidle');
      await expect(page).toHaveURL('/');
      expect(await page.evaluate(() => localStorage.getItem('accessToken'))).not.toBeNull();
    }
  });
}
