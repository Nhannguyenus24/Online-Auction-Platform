import { expect, test } from '@playwright/test';

import { logIn, mockApi, profile, violations } from './api';

test.afterEach(() => expect(violations.splice(0)).toEqual([]));

/** Stands in for Stripe's script: every card is accepted. */
const STRIPE = `window.Stripe = () => {
  const element = { mount: () => {}, on: () => element, off: () => {}, update: () => {}, destroy: () => {}, unmount: () => {} };
  return {
    elements: () => ({ create: () => element, getElement: () => element, update: () => {}, on: () => {}, off: () => {} }),
    createToken: () => {}, createPaymentMethod: () => {}, registerAppInfo: () => {}, _registerWrapper: () => {},
    confirmCardPayment: async (secret) => ({ paymentIntent: { id: 'pi_1', status: 'succeeded', secret } }),
  };
};`;

test('pays an order with the amount the server set', async ({ page }) => {
  let paid = false;
  const api = await mockApi(page, {
    'GET /api/auth/profile': profile,
    'GET /api/bidder/orders': () => ({
      orders: [{ id: 9, productId: 1, productTitle: 'Old lamp', amount: 310_000, status: 'pending', paymentStatus: paid ? 'completed' : 'pending' }],
      pageInfo: { currentPage: 1, totalPages: 1, totalItems: 1 },
    }),
    'POST /api/create-payment-intent': () => ({ clientSecret: 'secret', paymentIntentId: 'pi_1', orderId: 9, amount: 310_000, currency: 'vnd' }),
    'POST /api/confirm-payment': () => {
      paid = true;
      return { order: { id: 9, paymentStatus: 'completed' } };
    },
  });
  await page.route('https://js.stripe.com/**', (route) => route.fulfill({ contentType: 'text/javascript', body: STRIPE }));
  await logIn(page);
  await page.goto('/bidder/orders');
  await page.getByRole('button', { name: 'Pay Now' }).click();
  await page.getByRole('button', { name: /^Pay 310/ }).click();

  await expect(page.getByText('Payment successful!')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Pay Now' })).toHaveCount(0);
  expect(api.sent('POST /api/create-payment-intent')[0].body).toEqual({ orderId: 9, shippingAddress: expect.any(String) });
  expect(api.sent('POST /api/confirm-payment')[0].body).toEqual({ orderId: 9, paymentIntentId: 'pi_1' });
});
