// Everybody wants the same few things. Started by load_test.py.
import http from 'k6/http';
import { sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const { tokens, products } = JSON.parse(open('/work/load.json'));
const API = 'http://gateway:8080';

const accepted = new Counter('bids_accepted');
const refused = new Counter('bids_refused');
const broken = new Counter('requests_broken');
const bidTime = new Trend('bid_time', true);

export const options = {
  scenarios: {
    bidders: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '20s', target: tokens.length },
        { duration: '60s', target: tokens.length },
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    bids_accepted: ['count>100'],
    requests_broken: ['count==0'],
    bid_time: ['p(95)<500'],
    'http_req_duration{name:product}': ['p(95)<500'],
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  // Two of three bids go to the first product
  const product = Math.random() < 0.67 ? products[0] : products[Math.floor(Math.random() * products.length)];
  const headers = { Authorization: `Bearer ${tokens[__VU - 1]}`, 'Content-Type': 'application/json' };

  const page = http.get(`${API}/api/bidder/products/${product}`, { headers, tags: { name: 'product' } });
  if (page.status !== 200) {
    broken.add(1);
    console.error(`${page.status} ${page.body}`);
    sleep(5);
    return;
  }
  sleep(1 + Math.random());

  const raise = 10000 * Math.floor(Math.random() * 200);
  const answer = http.post(
    `${API}/api/bidder/products/${product}/bids`,
    JSON.stringify({ bidAmount: page.json('data.product.nextMinBid') + raise, confirmed: true }),
    { headers: { ...headers, 'Idempotency-Key': crypto.randomUUID() }, tags: { name: 'bid' } },
  );
  bidTime.add(answer.timings.duration);
  if (answer.status === 200) accepted.add(1);
  // Somebody else was faster, or this person leads already
  else if (/must be (at least|higher than)/.test(answer.body)) refused.add(1);
  else {
    broken.add(1);
    console.error(`${answer.status} ${answer.body}`);
  }
  sleep(1 + Math.random());
}
