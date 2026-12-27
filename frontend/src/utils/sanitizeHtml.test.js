import { expect, it } from 'vitest';

import { sanitizeHtml } from './sanitizeHtml';

it('keeps formatting and removes everything that can run or fake a form', () => {
  expect(sanitizeHtml('<p><b>Lamp</b></p>')).toBe('<p><b>Lamp</b></p>');
  const dirty = sanitizeHtml('<img src=x onerror=alert(1)><script>1</script><a href="javascript:x">a</a><form></form><svg onload=x>');
  expect(dirty).not.toMatch(/onerror|script|javascript|form|svg/);
  expect(sanitizeHtml(null)).toBe('');
});
