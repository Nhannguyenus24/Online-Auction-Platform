import { createContext } from 'react';
import { DEFAULT_LANGUAGE, translate } from './translate';

export const LanguageContext = createContext({
  language: DEFAULT_LANGUAGE,
  setLanguage: () => {},
  t: (text, params) => translate(DEFAULT_LANGUAGE, text, params),
});
