import { useMemo } from 'react';
import { CssBaseline, ThemeProvider as MuiThemeProvider, createTheme } from '@mui/material';

const ThemeProvider = ({ children }) => {
  const theme = useMemo(
    () =>
      createTheme({
        palette: {
          mode: 'light',
          primary: {
            main: '#1976d2',
            light: '#42a5f5',
            dark: '#1565c0',
            lighter: '#e3f2fd',
          },
          secondary: {
            main: '#dc004e',
            light: '#ff4081',
            dark: '#c51162',
          },
          success: { main: '#2e7d32', lighter: '#e8f5e9' },
          info: { main: '#0288d1', lighter: '#e1f5fe' },
          error: { main: '#d32f2f', lighter: '#ffebee' },
          background: {
            default: '#fafafa',
            paper: '#ffffff',
          },
          text: {
            primary: 'rgba(0, 0, 0, 0.87)',
            secondary: 'rgba(0, 0, 0, 0.6)',
          },
        },
        typography: {
          fontFamily: [
            '-apple-system',
            'BlinkMacSystemFont',
            '"Segoe UI"',
            'Roboto',
            '"Helvetica Neue"',
            'Arial',
            'sans-serif',
          ].join(','),
        },
        shape: {
          borderRadius: 8,
        },
        components: {
          MuiButton: {
            styleOverrides: {
              root: {
                textTransform: 'none',
                fontWeight: 600,
              },
            },
          },
          // MUI 9 made this 36px, which glues larger icons to their text
          MuiListItemIcon: {
            styleOverrides: {
              root: { minWidth: 56 },
            },
          },
          MuiCircularProgress: {
            styleOverrides: {
              root: {
                animationDuration: '1.2s',
              },
            },
          },
        },
      }),
    []
  );

  return (
    <MuiThemeProvider theme={theme}>
      <CssBaseline />
      {children}
    </MuiThemeProvider>
  );
};

export default ThemeProvider;
