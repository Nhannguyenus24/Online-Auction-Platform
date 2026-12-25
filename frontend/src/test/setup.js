import '@testing-library/jest-dom/vitest';

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('language', 'en');
  window.scrollTo = () => {};
});
