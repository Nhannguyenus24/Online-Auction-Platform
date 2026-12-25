import '@testing-library/jest-dom/vitest';

// Node 25 has a localStorage of its own that hides the one of jsdom
if (!globalThis.localStorage) {
  Object.defineProperty(globalThis, 'localStorage', { value: globalThis.jsdom.window.localStorage });
}

/** jsdom has no EventSource. Tests send events with EventSource.last.emit(name, data). */
globalThis.EventSource = class {
  static OPEN = 1;
  readyState = 1;
  listeners = {};
  constructor() {
    globalThis.EventSource.last = this;
  }
  addEventListener(name, listener) {
    this.listeners[name] = listener;
  }
  emit(name, data) {
    this.listeners[name]?.({ data: JSON.stringify(data) });
  }
  close() {
    this.readyState = 2;
  }
};

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('language', 'en');
  window.scrollTo = () => {};
});
