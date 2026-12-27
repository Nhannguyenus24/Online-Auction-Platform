import { useEffect, useState } from 'react';
import { Alert, Button, Container, Link, Paper, Stack, TextField, Typography } from '@mui/material';
import { QRCodeSVG } from 'qrcode.react';
import { authApi } from '../utils/api';
import { useAuth } from '../hooks/useAuth';
import { useTranslation } from '../i18n/useTranslation';

/** A form with one field. `action` gets what was typed; a refusal shows under the field. */
const OneFieldForm = ({ label, button, color, action, ...field }) => {
  const { t } = useTranslation();
  const [value, setValue] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async (event) => {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      await action(value);
    } catch (e) {
      setError(e.response?.data?.message || 'Something went wrong. Please try again.');
      setBusy(false);
    }
  };

  return (
    <Stack component="form" spacing={2} onSubmit={submit} sx={{ maxWidth: 360 }}>
      <TextField
        label={t(label)}
        value={value}
        onChange={(event) => setValue(event.target.value)}
        error={Boolean(error)}
        helperText={t(error)}
        required
        {...field}
      />
      <Button type="submit" variant="contained" color={color} disabled={busy}>
        {t(button)}
      </Button>
    </Stack>
  );
};

/** Turn two-step login on or off. Both end every session, so the user logs in again. */
const SecurityPage = () => {
  const { t } = useTranslation();
  const { logout } = useAuth();
  const [step, setStep] = useState({ name: 'loading' });

  useEffect(() => {
    authApi
      .getMfaStatus()
      .then(({ data }) => setStep({ name: data.enabled ? 'on' : 'off' }))
      .catch(() => setStep({ name: 'failed' }));
  }, []);

  const logInAgain = async () => {
    await logout();
    window.location.assign('/auth/login');
  };

  const content = {
    loading: () => null,
    failed: () => <Alert severity="error">{t('Could not load your settings. Please try again later.')}</Alert>,
    off: () => (
      <>
        <Typography>{t('Your account is protected by its password alone. With two-step login, nobody can log in without your phone. You need an authenticator app, such as Google Authenticator, 1Password or Aegis.')}</Typography>
        <Typography variant="body2" sx={{
          color: "text.secondary"
        }}>
          {t('You usually log in with Google? Set a password first:')}{' '}
          <Link href="/auth/forgot-password">{t('Forgot password?')}</Link>
        </Typography>
        <OneFieldForm
          key="off"
          label="Your password"
          type="password"
          autoComplete="current-password"
          button="Set up"
          action={async (password) => {
            const { data } = await authApi.setUpMfa(password);
            setStep({ name: 'scan', secret: data.secret, uri: data.uri });
          }}
        />
      </>
    ),
    scan: () => (
      <>
        <Typography>{t('Scan this with your authenticator app, then enter the code it shows.')}</Typography>
        <Paper variant="outlined" sx={{ p: 2, bgcolor: 'white', alignSelf: 'flex-start' }}>
          <QRCodeSVG value={step.uri} size={200} title={t('QR code for your authenticator app')} />
        </Paper>
        <Typography variant="body2" sx={{ wordBreak: 'break-all' }}>
          {t('Cannot scan it? Enter this key:')} <strong>{step.secret}</strong>
        </Typography>
        <OneFieldForm
          key="scan"
          label="Code"
          autoComplete="one-time-code"
          button="Turn on"
          action={async (code) => {
            const { data } = await authApi.enableMfa(code);
            setStep({ name: 'codes', codes: data.recoveryCodes });
          }}
        />
      </>
    ),
    codes: () => (
      <>
        <Alert severity="success">{t('Two-step login is on.')}</Alert>
        <Typography>{t('Keep these recovery codes somewhere safe, but not on your phone. Each one lets you in once if you lose your phone. You will not see them again.')}</Typography>
        <Paper variant="outlined" component="ul" sx={{ p: 2, m: 0, listStyle: 'none', fontFamily: 'monospace' }}>
          {step.codes.map((code) => (
            <li key={code}>{code}</li>
          ))}
        </Paper>
        <Button variant="contained" onClick={logInAgain} sx={{ alignSelf: 'flex-start' }}>{t('I saved them, log in again')}</Button>
      </>
    ),
    on: () => (
      <>
        <Alert severity="success">{t('Two-step login is on.')}</Alert>
        <Typography>{t('To turn it off, enter a code of your app or a recovery code. You will have to log in again.')}</Typography>
        <OneFieldForm
          key="on"
          label="Code"
          autoComplete="one-time-code"
          button="Turn off"
          color="error"
          action={async (code) => {
            await authApi.disableMfa(code);
            await logInAgain();
          }}
        />
      </>
    ),
  }[step.name];

  return (
    <Container maxWidth="sm" sx={{ py: 6 }}>
      <Typography variant="h4" component="h1" gutterBottom sx={{
        fontWeight: 700
      }}>{t('Two-step login')}</Typography>
      <Stack spacing={3}>
        {step.name === 'off' && window.location.search === '?required' && (
          <Alert severity="warning">{t('Your account can only be used in full with two-step login. Please turn it on.')}</Alert>
        )}
        {step.name === 'on' && window.location.search === '?required' && (
          <Alert severity="warning">{t('Please log out and log in again with a code.')}</Alert>
        )}
        {content()}
     </Stack>
    </Container>
  );
};

export default SecurityPage;
