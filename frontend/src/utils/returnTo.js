// Helpers for sending people to login and bringing them back afterwards.

export const LOGIN_PATH = '/auth/login';

/** Only same-site paths are allowed, so a crafted link cannot send people elsewhere. */
export const getSafeReturnTo = (value) => {
  if (typeof value !== 'string' || !/^\/(?![/\\])/.test(value)) return '/';
  if (value.startsWith('/auth/')) return '/';
  return value;
};

/** Build a login URL that remembers a location ({ pathname, search }). */
export const loginPathFor = (location) => {
  const target = getSafeReturnTo(`${location?.pathname || '/'}${location?.search || ''}`);
  return target === '/' ? LOGIN_PATH : `${LOGIN_PATH}?returnTo=${encodeURIComponent(target)}`;
};
