import { SignJWT } from 'jose';

const API = 'http://localhost:8080';

export const accessToken = (userId = 4) =>
  new SignJWT({ role: 'bidder', email: 'ann@example.com', type: 'access' })
    .setProtectedHeader({ alg: 'HS256' })
    .setSubject(String(userId))
    .setExpirationTime('15m')
    .sign(new TextEncoder().encode('not-a-secret-the-browser-does-not-verify-it'));

/** Things the page wanted to do but csp.js does not allow. */
export const violations = [];

const cors = {
  'Access-Control-Allow-Origin': 'http://localhost:4173',
  'Access-Control-Allow-Credentials': 'true',
  'Access-Control-Allow-Headers': 'authorization,content-type,idempotency-key',
  'Access-Control-Allow-Methods': 'GET,POST,PUT,PATCH,DELETE',
};

/**
 * Answer the API calls of a page. `routes` maps "METHOD /path" to a function that
 * gets the request and returns the data, or [status, message], or null to cut the
 * connection, { stream } to answer with server-sent events, or { list } for a
 * bare array as data. Other calls get an empty success. Nothing else leaves the
 * browser.
 */
export async function mockApi(page, routes) {
  page.on('console', (message) => {
    if (/Content Security Policy/.test(message.text())) violations.push(message.text());
  });
  await page.addInitScript(() => localStorage.setItem('language', 'en'));
  const requests = [];
  await page.route((url) => url.origin !== 'http://localhost:4173', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.origin !== API) {
      return route.abort();
    }
    if (request.method() === 'OPTIONS') {
      return route.fulfill({ status: 204, headers: cors });
    }
    const name = `${request.method()} ${url.pathname}`;
    requests.push({ name, headers: request.headers(), body: request.postDataJSON?.() ?? null });
    const answer = routes[name] ? await routes[name](request) : {};
    if (answer === null) {
      return route.abort('connectionreset');
    }
    if (answer.stream) {
      return route.fulfill({ status: 200, headers: { ...cors, 'Content-Type': 'text/event-stream' }, body: answer.stream });
    }
    const [status, message, data] = Array.isArray(answer) ? answer : [200, 'Success', answer.list ?? answer];
    return route.fulfill({
      status,
      headers: cors,
      json: { success: status < 400, statusCode: status, message, ...(data && { data }) },
    });
  });
  return { sent: (name) => requests.filter((r) => r.name === name) };
}

/** Open the site as a logged-in bidder. */
export async function logIn(page) {
  const token = await accessToken();
  await page.addInitScript((value) => localStorage.setItem('accessToken', value), token);
}

export const profile = () => ({
  profile: { userId: 4, email: 'ann@example.com', fullName: 'Ann', role: 'bidder', isVerified: true },
});
