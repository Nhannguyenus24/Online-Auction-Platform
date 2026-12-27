import { expect, test } from '@playwright/test';

import { logIn, mockApi, profile, violations } from './api';

test.afterEach(() => expect(violations.splice(0)).toEqual([]));

test('lists suspicious bidders and filters them', async ({ page }) => {
  await logIn(page);
  await mockApi(page, {
    'GET /api/auth/profile': () => ({ profile: { ...profile().profile, role: 'admin' } }),
    'GET /api/admin/suspicious-bidders': (request) =>
      new URL(request.url()).searchParams.get('minAuctions') === '10' ? { list: [] } : {
        list: [{ sellerId: 1, sellerName: 'Sam', bidderId: 2, bidderName: 'Shill', sharedAuctions: 6, wonAuctions: 0, allAuctions: 7 }],
      },
  });
  await page.goto('/admin/suspicious-bidders');
  await expect(page.getByRole('row', { name: /Shill \(#2\).*Sam \(#1\).*6.*0.*7/ })).toBeVisible();

  await page.getByLabel('Auctions together').click();
  await page.getByRole('option', { name: 'At least 10' }).click();
  await expect(page.getByText('No suspicious bidders found.')).toBeVisible();
});
