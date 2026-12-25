import { Alert, Button } from '@mui/material';
import { useTranslation } from '../i18n/useTranslation';

const ErrorState = ({ message, onRetry, sx }) => {
  const { t } = useTranslation();
  return (
    <Alert
      severity="error"
      sx={sx}
      action={
        onRetry && (
          <Button color="inherit" size="small" onClick={onRetry}>
            {t('Try again')}
          </Button>
        )
      }
    >
      {t(message)}
    </Alert>
  );
};

export default ErrorState;
