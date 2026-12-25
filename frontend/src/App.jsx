import { BrowserRouter } from "react-router-dom";
import MainRouter from "./routes/index.jsx";
import { HelmetProvider } from "react-helmet-async";
import { SnackbarProvider } from "notistack";
// components
import ThemeProvider from "./components/ThemeProvider";
import { AuthProvider } from "./contexts/JWTContext";
import LanguageProvider from "./i18n/LanguageProvider";

export default function App() {
  return (
    <HelmetProvider>
      <LanguageProvider>
        <ThemeProvider>
          <SnackbarProvider
            maxSnack={3}
            anchorOrigin={{
              vertical: 'top',
              horizontal: 'right',
            }}
            autoHideDuration={4000}
          >
            <AuthProvider>
              <BrowserRouter>
                <MainRouter />
              </BrowserRouter>
            </AuthProvider>
          </SnackbarProvider>
        </ThemeProvider>
      </LanguageProvider>
    </HelmetProvider>
  );
}
