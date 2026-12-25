import { normalizeTimestamp } from './formatTime';

const SECOND = 1000;
const MINUTE = 60 * SECOND;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

/** Auctions inside this window are highlighted as urgent. */
export const URGENT_MS = 5 * MINUTE;

const pad = (num) => String(num).padStart(2, '0');

/** Milliseconds until endTime, or null when there is no end time. */
export const getRemainingMs = (endTime, now = Date.now()) => {
  if (endTime === null || endTime === undefined || endTime === '') return null;
  return normalizeTimestamp(endTime).getTime() - now;
};

/** Short "2d 03h 10m" style text. `t` translates the unit pattern. */
export const formatRemaining = (ms, t = (text) => text) => {
  if (ms === null) return t('N/A');
  if (ms <= 0) return t('Ended');

  const days = Math.floor(ms / DAY);
  const hours = Math.floor((ms % DAY) / HOUR);
  const minutes = Math.floor((ms % HOUR) / MINUTE);
  const seconds = Math.floor((ms % MINUTE) / SECOND);

  if (days > 0) return t('{d}d {h}h {m}m', { d: days, h: pad(hours), m: pad(minutes) });
  if (hours > 0) return t('{h}h {m}m {s}s', { h: pad(hours), m: pad(minutes), s: pad(seconds) });
  return t('{m}m {s}s', { m: pad(minutes), s: pad(seconds) });
};
