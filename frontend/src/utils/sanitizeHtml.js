import DOMPurify from 'dompurify';

/** Clean HTML written by a user before it goes into the page. */
export const sanitizeHtml = (html) => DOMPurify.sanitize(html || '', { USE_PROFILES: { html: true }, FORBID_TAGS: ['style', 'form'] });
