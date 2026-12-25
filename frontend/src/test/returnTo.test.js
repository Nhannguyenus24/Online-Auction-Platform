import { getSafeReturnTo, loginPathFor } from '../utils/returnTo';

test('keeps the page and its search text', () => {
  const path = loginPathFor({ pathname: '/search', search: '?q=watch' });
  expect(new URLSearchParams(path.split('?')[1]).get('returnTo')).toBe('/search?q=watch');
});

test.each(['https://evil.example', '//evil.example', '/\\evil.example', 'javascript:alert(1)', '/auth/login', '', null])(
  'goes home instead of %s',
  (value) => {
    expect(getSafeReturnTo(value)).toBe('/');
  }
);
