const origin = (url, fallback) => new URL(url || fallback).origin;

/**
 * What the pages may load and talk to. If somebody manages to put a script into a
 * page, the browser neither runs it nor sends the login token to another site.
 * A new third-party script or API must be added here.
 */
export function contentSecurityPolicy(env) {
  const api = origin(env.VITE_API_URL, 'http://localhost:8080');
  const chatApi = origin(env.VITE_CHAT_API_URL, 'http://localhost:8085');
  const chatSocket = origin(env.VITE_CHAT_WS_URL, 'http://localhost:8085/ws-chat');
  const recaptcha = 'https://www.google.com/recaptcha/';
  const stripe = 'https://js.stripe.com https://*.js.stripe.com';

  return Object.entries({
    'default-src': "'self'",
    'script-src': `'self' ${recaptcha} https://www.gstatic.com/recaptcha/ https://accounts.google.com/gsi/client ${stripe}`,
    // MUI writes its styles into the page
    'style-src': "'self' 'unsafe-inline' https://accounts.google.com/gsi/style",
    // Sellers may link to pictures on any site
    'img-src': "'self' data: blob: https:",
    'font-src': "'self' data:",
    'connect-src': [...new Set(["'self'", api, chatApi, chatSocket, chatSocket.replace(/^http/, 'ws'),
      'https://accounts.google.com/gsi/', recaptcha, 'https://api.stripe.com'])].join(' '),
    // SockJS opens a frame of the chat server where WebSocket is blocked
    'frame-src': `${recaptcha} https://recaptcha.google.com/recaptcha/ https://accounts.google.com/gsi/ ${stripe} https://hooks.stripe.com ${chatSocket}`,
    'object-src': "'none'",
    'base-uri': "'self'",
    'form-action': "'self'",
  }).map(([name, sources]) => `${name} ${sources}`).join('; ');
}

/** Puts the policy into the built page. The dev server needs inline scripts, so it has none. */
export const cspPlugin = (env) => ({
  name: 'content-security-policy',
  apply: 'build',
  transformIndexHtml: () => [{
    tag: 'meta',
    attrs: { 'http-equiv': 'Content-Security-Policy', content: contentSecurityPolicy(env) },
    injectTo: 'head-prepend',
  }],
});
