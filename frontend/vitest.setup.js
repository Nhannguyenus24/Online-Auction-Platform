// Node 25 has a localStorage of its own that hides the one of jsdom
if (!globalThis.localStorage) {
  Object.defineProperty(globalThis, 'localStorage', { value: globalThis.jsdom.window.localStorage });
}
