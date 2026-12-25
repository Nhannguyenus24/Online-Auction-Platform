import vi from './vi';

export const LANGUAGES = [
  { code: 'vi', label: 'Tiếng Việt' },
  { code: 'en', label: 'English' },
];
export const DEFAULT_LANGUAGE = 'vi';
export const STORAGE_KEY = 'language';

// English source text is the key, so untranslated text still reads correctly.
const DICTIONARIES = { vi, en: {} };

export const translate = (language, text, params) => {
  if (typeof text !== 'string') return text;
  const translated = DICTIONARIES[language]?.[text] ?? text;
  if (!params) return translated;
  return translated.replace(/\{(\w+)\}/g, (match, name) =>
    params[name] === undefined ? match : String(params[name])
  );
};

export const getStoredLanguage = () => {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    return LANGUAGES.some(({ code }) => code === stored) ? stored : DEFAULT_LANGUAGE;
  } catch {
    return DEFAULT_LANGUAGE;
  }
};
