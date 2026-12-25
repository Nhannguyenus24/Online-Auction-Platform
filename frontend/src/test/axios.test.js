import { unwrapEnvelope } from '../utils/axios';

test('lifts gateway fields to the top level', () => {
  const body = { success: true, statusCode: 200, message: 'Success', data: { products: [1], total: 1 } };
  expect(unwrapEnvelope(body)).toMatchObject({ success: true, message: 'Success', products: [1], total: 1 });
});

test('leaves errors, lists and other services alone', () => {
  const failed = { success: false, statusCode: 400, message: 'Too low', data: null };
  const list = { success: true, statusCode: 200, data: [1, 2] };
  expect(unwrapEnvelope(failed)).toBe(failed);
  expect(unwrapEnvelope(list)).toBe(list);
  expect(unwrapEnvelope([1])).toEqual([1]);
  expect(unwrapEnvelope('')).toBe('');
});
