import { auctionSchema, clearDraft, getDefaultValues, loadDraft, saveDraft } from '../utils/auctionForm';

const valid = () => ({
  ...getDefaultValues(),
  title: 'Vintage camera',
  parentCategory: '1',
  childCategory: '2',
  description: '<p>Works well, a few small scratches.</p>',
  images: [1, 2, 3],
  startingPrice: '100000',
  bidIncrement: '10000',
});

const errorFor = (values) => auctionSchema.validate(values).then(() => null, (error) => error.message);

test('accepts a complete auction without a Buy Now price', async () => {
  expect(await errorFor(valid())).toBeNull();
});

test.each([
  [{ images: [1, 2] }, 'Please upload at least 3 images'],
  [{ buyNowPrice: '90000' }, 'Buy Now price must be higher than the starting price'],
  [{ description: '<p>&nbsp;</p>' }, 'Description must be at least 20 characters'],
  [{ startsAt: '2020-01-01T10:00' }, 'Start date must be in the future'],
])('rejects %o', async (change, message) => {
  expect(await errorFor({ ...valid(), ...change })).toBe(message);
});

test('restores a draft for the same user only', () => {
  saveDraft('u1', valid());
  expect(loadDraft('u1')).toMatchObject({ title: 'Vintage camera', images: [] });
  expect(loadDraft('u2')).toBeNull();
  clearDraft('u1');
  expect(loadDraft('u1')).toBeNull();
});
