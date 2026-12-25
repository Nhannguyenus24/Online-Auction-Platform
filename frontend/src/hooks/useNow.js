import { useSyncExternalStore } from 'react';

// One shared one-second timer, however many countdowns are on the page.
const listeners = new Set();
let timer = null;
let now = Date.now();

const subscribe = (listener) => {
  listeners.add(listener);
  if (!timer) {
    now = Date.now();
    timer = setInterval(() => {
      now = Date.now();
      listeners.forEach((notify) => notify());
    }, 1000);
  }
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      clearInterval(timer);
      timer = null;
    }
  };
};

/** Current time in ms, updated every second. */
export const useNow = () => useSyncExternalStore(subscribe, () => now);
