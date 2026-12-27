import { expect, test } from '@playwright/test';

import { logIn, mockApi, profile, violations } from './api';

test.afterEach(() => expect(violations.splice(0)).toEqual([]));

const BIDS = 'POST /api/bidder/products/1/bids';

async function openBidDialog(page, placeBid, changes = {}, more = {}) {
  const day = 86_400;
  const now = Math.floor(Date.now() / 1000);
  const api = await mockApi(page, {
    'GET /api/auth/profile': profile,
    'GET /api/bidder/products/1': () => ({
      product: {
        id: 1, title: 'Old lamp', sellerId: 2, sellerName: 'Sam', status: 'active',
        startingPrice: 100_000, currentPrice: 200_000, stepPrice: 10_000, nextMinBid: 210_000,
        startsAt: now - day, endsAt: now + day, createdAt: now - day, bidsCount: 3, images: [], ...changes,
      },
    }),
    [BIDS]: placeBid,
    ...more,
  });
  await logIn(page);
  await page.goto('/product/1');
  await page.getByRole('button', { name: /place.*bid/i }).first().click();
  return api;
}

const amount = (page) => page.getByLabel('Your Maximum Bid Amount');
const confirm = (page) => page.getByRole('dialog').getByRole('button', { name: /^(Confirm Bid|Bid )/ });

test('places a bid and says whether it leads', async ({ page }) => {
  const api = await openBidDialog(page, () => ({ bidId: 9, isHighestBidder: true, currentPrice: 210_000 }));
  await amount(page).fill('205000');
  await expect(confirm(page)).toBeDisabled(); // below the minimum the server gave
  await amount(page).fill('300000');
  await confirm(page).click();
  await expect(page.getByText(/^Your maximum bid of .* was placed$/)).toBeVisible();

  const [bid] = api.sent(BIDS);
  expect(bid.body).toEqual({ bidAmount: 300_000, confirmed: false });
  expect(bid.headers['idempotency-key']).toMatch(/^[0-9a-f-]{36}$/);
});

test('says so when somebody else has a higher maximum', async ({ page }) => {
  await openBidDialog(page, () => ({ bidId: 9, isHighestBidder: false, currentPrice: 310_000 }));
  await amount(page).fill('300000');
  await confirm(page).click();
  await expect(page.getByText(/someone else has a higher maximum/)).toBeVisible();
});

test('sends the same key when a bid is tried again, and a new one for a new amount', async ({ page }) => {
  let attempt = 0;
  const api = await openBidDialog(page, () => (++attempt < 3 ? null : { bidId: 9, isHighestBidder: true }));
  await amount(page).fill('300000');
  await confirm(page).click();
  await expect.poll(() => api.sent(BIDS).length).toBe(1);
  await confirm(page).click();
  await expect.poll(() => api.sent(BIDS).length).toBe(2);
  await amount(page).fill('400000');
  await confirm(page).click();
  await expect.poll(() => api.sent(BIDS).length).toBe(3);

  const keys = api.sent(BIDS).map((bid) => bid.headers['idempotency-key']);
  expect(keys[0]).toBe(keys[1]);
  expect(keys[2]).not.toBe(keys[0]);
});

for (const accepts of [true, false]) {
  test(`asks about an unusually high bid, the bidder ${accepts ? 'confirms' : 'declines'}`, async ({ page }) => {
    const api = await openBidDialog(page, (request) =>
      (request.postDataJSON().confirmed ? { bidId: 9, isHighestBidder: true } : [409, 'Please confirm the amount.']));
    await amount(page).fill('30000000');
    await confirm(page).click();
    await expect(page.getByText(/far above the current price/)).toBeVisible();
    await page.getByRole('button', { name: accepts ? /^Yes, bid / : 'Cancel' }).click();

    if (accepts) {
      await expect(page.getByText(/^Your maximum bid of .* was placed$/)).toBeVisible();
      const [first, second] = api.sent(BIDS);
      expect(second.headers['idempotency-key']).toBe(first.headers['idempotency-key']);
    } else {
      await page.waitForTimeout(300);
      expect(api.sent(BIDS)).toHaveLength(1);
    }
  });
}

test('shows a price change while the page is open', async ({ page }) => {
  let bidders = 0;
  await openBidDialog(page, () => null, {}, {
    'GET /api/guest/products/1/live': () => ({
      stream: `event: price\ndata: ${JSON.stringify({
        productId: 1, currentPrice: 450_000, nextMinBid: 460_000, bidsCount: 4,
        endsAt: Math.floor(Date.now() / 1000) + 900, status: 'active',
      })}\n\n`,
    }),
    'GET /api/bidder/products/1/top-bidders': () => {
      bidders += 1;
      return { topBidders: [] };
    },
  });
  await expect(page.getByRole('dialog').getByText(/460\.000/).first()).toBeVisible({ timeout: 15_000 });
  await amount(page).fill('455000');
  await expect(confirm(page)).toBeDisabled();
  await expect.poll(() => bidders).toBeGreaterThan(1);
});
