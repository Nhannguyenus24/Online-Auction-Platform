import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import axios from 'axios';

import axiosInstance, { refreshAccessToken } from './axios';

/** Answer requests without a network and remember them. */
const serve = (handler) => {
  const requests = [];
  axiosInstance.defaults.adapter = async (config) => {
    requests.push(config);
    const { status = 200, data = {} } = handler(config, requests.length);
    const response = { status, data, headers: {}, config };
    if (status >= 400) {
      throw new axios.AxiosError('failed', 'ERR', config, null, response);
    }
    return response;
  };
  return requests;
};

beforeEach(() => localStorage.setItem('accessToken', 'old'));
afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('axiosInstance', () => {
  it('keeps the headers of a call and adds the token', async () => {
    const requests = serve(() => ({}));
    await axiosInstance.post('/bids', { bidAmount: 1 }, { headers: { 'Idempotency-Key': 'key' } });
    expect(requests[0].headers.get('Idempotency-Key')).toBe('key');
    expect(requests[0].headers.get('Authorization')).toBe('Bearer old');
    expect(requests[0].headers.get('Content-Type')).toContain('application/json');
  });

  it('does not set a content type for uploads', async () => {
    const requests = serve(() => ({}));
    await axiosInstance.post('/images', new FormData());
    expect(String(requests[0].headers.get('Content-Type'))).not.toContain('json');
  });

  it('lifts data out of the envelope of the gateway', async () => {
    serve(() => ({ data: { success: true, statusCode: 200, message: 'ok', data: { bidId: 5 } } }));
    expect((await axiosInstance.get('/x')).data).toMatchObject({ success: true, statusCode: 200, message: 'ok', bidId: 5 });
  });

  it('renews an expired token once and repeats the call with the same key', async () => {
    const refresh = vi.spyOn(axios, 'post').mockResolvedValue({ data: { data: { accessToken: 'new' }, success: true, statusCode: 200 } });
    const requests = serve((config) => (config.headers.get('Authorization') === 'Bearer new' ? {} : { status: 401 }));
    await Promise.all([
      axiosInstance.post('/a', {}, { headers: { 'Idempotency-Key': 'a' } }),
      axiosInstance.post('/b', {}, { headers: { 'Idempotency-Key': 'b' } }),
    ]);
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(requests.map((r) => r.headers.get('Idempotency-Key')).sort()).toEqual(['a', 'a', 'b', 'b']);
    expect(localStorage.getItem('accessToken')).toBe('new');
  });

  it('refuses a refresh answer without a token', async () => {
    vi.spyOn(axios, 'post').mockResolvedValue({ data: {} });
    await expect(refreshAccessToken()).rejects.toThrow();
  });
});
