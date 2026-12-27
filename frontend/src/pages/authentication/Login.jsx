import { useState, useRef } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { useForm, Controller } from "react-hook-form";
import { yupResolver } from "@hookform/resolvers/yup";
import * as yup from "yup";
import {
  Alert,
  Button,
  Checkbox,
  Divider,
  FormControlLabel,
  IconButton,
  InputAdornment,
  Stack,
  TextField,
  CircularProgress,
} from "@mui/material";
import { Gavel, Google, Visibility, VisibilityOff } from "@mui/icons-material";
import { GoogleOAuthProvider, GoogleLogin } from "@react-oauth/google";
import AuthLayout from "../../layouts/AuthLayout";
import { authApi } from "../../utils/api";
import { useAuth } from "../../hooks/useAuth";
import { getSafeReturnTo } from "../../utils/returnTo";
import ReCaptcha from "../../components/ReCaptcha";
import { useTranslation } from '../../i18n/useTranslation';

const loginSchema = yup.object({
  email: yup.string().email("Enter a valid email address.").required("Email is required."),
  password: yup.string().required("Password is required."),
  remember: yup.boolean(),
  recaptcha: yup.string().required("Please complete the reCAPTCHA verification."),
});

const defaultValues = { email: "", password: "", remember: true, recaptcha: "" };

const Login = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const returnTo = getSafeReturnTo(searchParams.get("returnTo"));
  const { login: authLogin } = useAuth();
  const [showPassword, setShowPassword] = useState(false);
  const [status, setStatus] = useState(null);
  const [errorMessage, setErrorMessage] = useState("");
  const [recaptchaValue, setRecaptchaValue] = useState(null);
  const [busy, setBusy] = useState(false);
  const recaptchaRef = useRef(null);
  // Set while the login waits for a code: sends it again, with the code
  const [loginWithCode, setLoginWithCode] = useState(null);
  const [mfaCode, setMfaCode] = useState("");

  const {
    control,
    handleSubmit,
    setValue,
    formState: { errors, isSubmitting },
  } = useForm({
    resolver: yupResolver(loginSchema),
    defaultValues,
    mode: "onBlur",
  });

  const handleRecaptchaChange = (value) => {
    setRecaptchaValue(value);
    setValue("recaptcha", value || "", { shouldValidate: true });
  };

  const handleRecaptchaExpired = () => {
    setRecaptchaValue(null);
    setValue("recaptcha", "", { shouldValidate: true });
  };

  /** Log in, or ask for the code of the authenticator app if the account needs one. */
  const logIn = async (send, code) => {
    const response = await send(code);
    if (response.mfaRequired) {
      setMfaCode("");
      setLoginWithCode(() => send);
      return;
    }
    if (!response.accessToken) {
      throw new Error("No access token received from server");
    }
    await authLogin(response.accessToken, response.user || null);
    setStatus("success");
    navigate(returnTo, { replace: true });
  };

  const showError = (error, fallback) => {
    setErrorMessage(error.response?.data?.message || error.message || fallback);
    setStatus("error");
  };

  const handleGoogleSuccess = async (credentialResponse) => {
    setBusy(true);
    setErrorMessage("");
    setStatus(null);

    try {
      await logIn((code) =>
        authApi.loginWithGoogle({ googleIdToken: credentialResponse.credential, mfaCode: code })
      );
    } catch (error) {
      showError(error, "Google login failed. Please try again.");
    } finally {
      setBusy(false);
    }
  };

  const submitCode = async (event) => {
    event.preventDefault();
    setBusy(true);
    setStatus(null);
    try {
      await logIn(loginWithCode, mfaCode);
    } catch (error) {
      showError(error, "Login failed. Please try again.");
    } finally {
      setBusy(false);
    }
  };

  const handleGoogleError = () => {
    setErrorMessage("Google login failed. Please try again.");
    setStatus("error");
    setBusy(false);
  };

  const onSubmit = async (data) => {
    setStatus(null);
    setErrorMessage("");

    if (!recaptchaValue) {
      setErrorMessage("Please complete the reCAPTCHA verification.");
      setStatus("error");
      return;
    }

    try {
      await logIn((code) =>
        authApi.login({
          email: data.email,
          password: data.password,
          recaptchaToken: recaptchaValue,
          mfaCode: code,
        })
      );
    } catch (error) {
      showError(error, "Login failed. Please try again.");
      // Reset reCAPTCHA on error
      if (recaptchaRef.current?.reset) {
        recaptchaRef.current.reset();
      }
      setRecaptchaValue(null);
      setValue("recaptcha", "", { shouldValidate: true });
    }
  };

  if (loginWithCode) {
    return (
      <AuthLayout
        title={t('Two-step login')}
        subtitle={t('Enter the code of your authenticator app, or a recovery code.')}
        icon={<Gavel color="primary" fontSize="large" />}
        footerLinks={[]}
      >
        <Stack component="form" spacing={2.5} onSubmit={submitCode}>
          {status === "error" && <Alert severity="error">{t(errorMessage)}</Alert>}
          <TextField
            label={t('Code')}
            value={mfaCode}
            onChange={(event) => setMfaCode(event.target.value)}
            autoComplete="one-time-code"
            autoFocus
            required
            fullWidth
          />
          <Button type="submit" variant="contained" size="large" disabled={busy}>
            {t('Sign in')}
          </Button>
          <Button
            onClick={() => {
              setStatus(null);
              setLoginWithCode(null);
              handleRecaptchaExpired(); // it was used for the first step
            }}
          >
            {t('Back')}
          </Button>
        </Stack>
      </AuthLayout>
    );
  }

  return (
    <AuthLayout
      title={t('Welcome back')}
      subtitle={t('Sign in to monitor bids, manage listings, and access real-time insights.')}
      icon={<Gavel color="primary" fontSize="large" />}
      footerLinks={[
        { label: "Forgot password?", to: "/auth/forgot-password" },
        {
          label: "Create account",
          to: returnTo === "/" ? "/auth/register" : `/auth/register?returnTo=${encodeURIComponent(returnTo)}`,
        },
      ]}
    >
      <Stack component="form" spacing={2.5} onSubmit={handleSubmit(onSubmit)}>
        {status === "success" && (
          <Alert severity="success" sx={{ py: 1 }}>
            {t('Sign-in successful. Taking you back…')}
          </Alert>
        )}
        {status === "error" && (
          <Alert severity="error" sx={{ py: 1 }}>
            {t(errorMessage)}
          </Alert>
        )}

        <Controller
          name="email"
          control={control}
          render={({ field }) => (
            <TextField
              {...field}
              label={t('Email address')}
              type="email"
              required
              fullWidth
              error={Boolean(errors.email)}
              helperText={t(errors.email?.message)}
            />
          )}
        />

        <Controller
          name="password"
          control={control}
          render={({ field }) => (
            <TextField
              {...field}
              label={t('Password')}
              type={showPassword ? "text" : "password"}
              required
              fullWidth
              error={Boolean(errors.password)}
              helperText={t(errors.password?.message)}
              slotProps={{
                input: {
                  endAdornment: (
                    <InputAdornment position="end">
                      <IconButton
                        aria-label={t('toggle password visibility')}
                        onClick={() => setShowPassword((prev) => !prev)}
                        edge="end"
                      >
                        {showPassword ? <VisibilityOff /> : <Visibility />}
                      </IconButton>
                    </InputAdornment>
                  ),
                }
              }}
            />
          )}
        />

        <Controller
          name="remember"
          control={control}
          render={({ field: { value, onChange } }) => (
            <FormControlLabel
              control={<Checkbox checked={value} onChange={onChange} />}
              label={t('Keep me signed in')}
            />
          )}
        />

        <ReCaptcha
          onChange={handleRecaptchaChange}
          onExpired={handleRecaptchaExpired}
          resetRef={recaptchaRef}
        />
        {errors.recaptcha && (
          <Alert severity="error" sx={{ py: 0.5, mt: -1 }}>
            {t(errors.recaptcha.message)}
          </Alert>
        )}

        <Button type="submit" variant="contained" size="large" disabled={isSubmitting}>
          {isSubmitting ? t('Signing in...') : t('Sign in')}
        </Button>

        <Divider>{t('or continue with')}</Divider>

        <GoogleOAuthProvider clientId={import.meta.env.VITE_GOOGLE_CLIENT_ID}>
          <div style={{ width: "100%", display: "flex", justifyContent: "center" }}>
            {busy ? (
              <CircularProgress />
            ) : (
              <GoogleLogin
                onSuccess={handleGoogleSuccess}
                onError={handleGoogleError}
                width="330"
              />
            )}
          </div>
        </GoogleOAuthProvider>
      </Stack>
    </AuthLayout>
  );
};

export default Login;
