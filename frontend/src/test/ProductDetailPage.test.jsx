import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ProductDetailPage from '../pages/ProductDetailPage';
import { productApi } from '../services/productApi';
import { renderPage } from './renderApp';

const product = {
  id: 7,
  title: 'Vintage camera',
  description: '<p>Works well</p>',
  currentPrice: 1000000,
  stepPrice: 50000,
  startingPrice: 500000,
  buyNowPrice: 0,
  sellerId: 99,
  sellerName: 'Lan',
  status: 'active',
  startsAt: Math.floor(Date.now() / 1000) - 3600,
  endsAt: Math.floor(Date.now() / 1000) + 86400,
  images: [],
};
const bidder = { user: { id: 1, roleName: 'BIDDER' }, isAuthenticated: true };
const open = (options) => renderPage(<ProductDetailPage />, { path: '/product/:id', entry: '/product/7', ...options });

const change = (fields) =>
  act(() =>
    EventSource.last.emit('price', {
      productId: 7, currentPrice: 1000000, nextMinBid: 1050000, bidsCount: 1, endsAt: product.endsAt, status: 'active', ...fields,
    })
  );

let topBidders;
beforeEach(() => {
  topBidders = [{ bidderId: 2, bidderName: 'An', bidAmount: 1000000 }];
  vi.spyOn(productApi, 'getProductById').mockImplementation(async () => ({ product }));
  vi.spyOn(productApi, 'getTopBidders').mockImplementation(async () => ({ topBidders }));
  vi.spyOn(productApi, 'getRelatedProducts').mockResolvedValue({ products: [] });
  vi.spyOn(productApi, 'getProductsByCategory').mockResolvedValue({ products: [] });
});
afterEach(() => vi.restoreAllMocks());

test('a visitor sees the product they clicked, and bidding asks them to sign in', async () => {
  productApi.getProductById.mockRejectedValue(new Error('404'));
  open({ entry: { pathname: '/product/7', state: { product } } });
  expect(await screen.findByRole('heading', { name: 'Vintage camera' })).toBeInTheDocument();
  await userEvent.click(screen.getAllByRole('button', { name: 'Place Bid' })[0]);
  expect(screen.getByTestId('path')).toHaveTextContent('/auth/login?returnTo=%2Fproduct%2F7');
});

test('a visitor with only a link is asked to sign in', async () => {
  productApi.getProductById.mockRejectedValue(new Error('404'));
  open();
  expect(await screen.findByText('Sign in to view this product')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Login' })).toHaveAttribute('href', '/auth/login?returnTo=%2Fproduct%2F7');
});

test('the bid starts at the minimum, is checked, and is sent once', async () => {
  let finish;
  const placeBid = vi.spyOn(productApi, 'placeBid').mockReturnValue(new Promise((resolve) => (finish = resolve)));
  open({ auth: bidder });
  await userEvent.click((await screen.findAllByRole('button', { name: 'Place Bid' }))[0]);

  const dialog = within(screen.getByRole('dialog'));
  const input = dialog.getByLabelText('Your Maximum Bid Amount');
  expect(input).toHaveValue('1.050.000');

  await userEvent.clear(input);
  await userEvent.type(input, '1000');
  expect(dialog.getByRole('button', { name: 'Confirm Bid' })).toBeDisabled();

  await userEvent.clear(input);
  await userEvent.type(input, '1100000');
  await userEvent.dblClick(dialog.getByRole('button', { name: /^Bid 1\.100\.000/ }));
  expect(placeBid).toHaveBeenCalledTimes(1);
  expect(placeBid).toHaveBeenCalledWith(7, 1100000, { requestId: expect.any(String), confirmed: false });
  finish({ isHighestBidder: true });
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
});

test('a rejected bid keeps the dialog open with the reason', async () => {
  vi.spyOn(productApi, 'placeBid').mockRejectedValue(new Error('Bid is too low'));
  open({ auth: bidder });
  await userEvent.click((await screen.findAllByRole('button', { name: 'Place Bid' }))[0]);
  await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: /^Bid / }));
  expect(await screen.findByText('Bid is too low')).toBeInTheDocument();
});

test('an unusually high bid needs a second confirmation and keeps its id', async () => {
  const placeBid = vi
    .spyOn(productApi, 'placeBid')
    .mockRejectedValueOnce(Object.assign(new Error(), { response: { status: 409 } }))
    .mockResolvedValue({ isHighestBidder: false });
  open({ auth: bidder });
  await userEvent.click((await screen.findAllByRole('button', { name: 'Place Bid' }))[0]);
  await userEvent.click(screen.getByRole('button', { name: /^Bid / }));
  await userEvent.click(await screen.findByRole('button', { name: /^Yes, bid / }));
  expect(await screen.findByText(/someone else has a higher maximum/)).toBeInTheDocument();
  const [first, second] = placeBid.mock.calls.map((call) => call[2]);
  expect(first.confirmed).toBe(false);
  expect(second).toEqual({ requestId: first.requestId, confirmed: true });
});

test('a live price shows when someone outbids you', async () => {
  topBidders = [{ bidderId: 1, bidderName: 'Me', bidAmount: 1000000 }];
  open({ auth: bidder });
  expect(await screen.findByText("You're leading this auction")).toBeInTheDocument();
  const views = productApi.getProductById.mock.calls.length;
  topBidders = [{ bidderId: 2, bidderName: 'An', bidAmount: 1050000 }, ...topBidders];
  change({ currentPrice: 1050000, nextMinBid: 1100000 });
  expect(await screen.findByText(/You've been outbid/, {}, { timeout: 8000 })).toBeInTheDocument();
  expect(productApi.getProductById.mock.calls.length).toBe(views + 1);
});

test('the price refreshes when a losing bid pushes it up', async () => {
  topBidders = [{ bidderId: 1, bidderName: 'Me', bidAmount: 2000000 }];
  open({ auth: bidder });
  await screen.findByText("You're leading this auction");
  productApi.getProductById.mockResolvedValue({ product: { ...product, currentPrice: 1550000 } });
  topBidders = [...topBidders, { bidderId: 2, bidderName: 'An', bidAmount: 1500000 }];
  change({ currentPrice: 1550000, nextMinBid: 1600000 });
  expect((await screen.findAllByText(/1\.550\.000/, {}, { timeout: 8000 })).length).toBeGreaterThan(0);
  expect(screen.getByText("You're leading this auction")).toBeInTheDocument();
});

test('a visitor sees live prices too, without asking for the bids', async () => {
  productApi.getProductById.mockRejectedValue(new Error('404'));
  open({ entry: { pathname: '/product/7', state: { product } } });
  await screen.findByRole('heading', { name: 'Vintage camera' });
  change({ currentPrice: 1700000, nextMinBid: 1750000 });
  expect((await screen.findAllByText(/1\.700\.000/)).length).toBeGreaterThan(0);
  expect(productApi.getTopBidders).not.toHaveBeenCalled();
});

test('the seller must give a reason to reject a bid', async () => {
  const rejectBid = vi.spyOn(productApi, 'rejectBid').mockResolvedValue({});
  open({ auth: { user: { id: 99, roleName: 'SELLER' }, isAuthenticated: true } });
  await userEvent.click(await screen.findByRole('button', { name: 'Reject bid from An' }));
  const dialog = within(screen.getByRole('dialog'));
  expect(dialog.getByRole('button', { name: 'Reject Bid' })).toBeDisabled();
  await userEvent.type(dialog.getByLabelText(/Reason/), 'Unpaid orders');
  await userEvent.click(dialog.getByRole('button', { name: 'Reject Bid' }));
  expect(rejectBid).toHaveBeenCalledWith(7, 2, 'Unpaid orders');
});

test('the seller cannot bid on their own product', async () => {
  open({ auth: { user: { id: 99, roleName: 'SELLER' }, isAuthenticated: true } });
  expect(await screen.findByText('This is your listing.')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Place Bid' })).not.toBeInTheDocument();
});

test('a script hidden in the description is removed', async () => {
  const description = '<p>Works well</p><img src="x" onerror="alert(1)"><script>alert(1)</script>';
  productApi.getProductById.mockResolvedValue({ product: { ...product, description } });
  open({ auth: bidder });
  const text = await screen.findByText('Works well');
  expect(text.parentElement.querySelector('script')).toBeNull();
  expect(text.parentElement.querySelector('img')).not.toHaveAttribute('onerror');
});
