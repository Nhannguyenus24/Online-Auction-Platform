/* eslint-disable react-refresh/only-export-components */
import { HelmetProvider } from 'react-helmet-async';
import { SnackbarProvider } from 'notistack';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { render } from '@testing-library/react';
import { AuthContext } from '../contexts/JWTContext';
import LanguageProvider from '../i18n/LanguageProvider';

const CurrentPath = () => {
  const location = useLocation();
  return <div data-testid="path">{location.pathname + location.search}</div>;
};

/** Render one page at `entry`. Other addresses only show where the user ended up. */
export const renderPage = (element, { path, entry, auth = {} }) =>
  render(
    <HelmetProvider>
      <LanguageProvider>
        <SnackbarProvider>
          <AuthContext.Provider
            value={{ user: null, isAuthenticated: false, isInitialized: true, login: async () => {}, ...auth }}
          >
            <MemoryRouter initialEntries={[entry]}>
              <CurrentPath />
              <Routes>
                <Route path={path} element={element} />
                <Route path="*" element={null} />
              </Routes>
            </MemoryRouter>
          </AuthContext.Provider>
        </SnackbarProvider>
      </LanguageProvider>
    </HelmetProvider>
  );
