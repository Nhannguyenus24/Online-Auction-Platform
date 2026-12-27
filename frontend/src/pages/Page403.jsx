import { Button, Container, Stack } from '@mui/material';
import { LockOutlined } from '@mui/icons-material';
import { Link as RouterLink, useNavigate } from 'react-router-dom';
import Page from '../components/Page';
import EmptyState from '../components/EmptyState';
import { useTranslation } from '../i18n/useTranslation';

export default function Page403() {
  const navigate = useNavigate();
  const { t } = useTranslation();

  return (
    <Page title={t('No permission')}>
      <Container maxWidth="sm" sx={{ py: 8 }}>
        <EmptyState
          icon={<LockOutlined />}
          title={t("You don't have permission to view this page")}
          description={t('Your account type cannot open this page. Sign in with a different account if you need it.')}
          action={
            <Stack direction="row" spacing={2} sx={{
              justifyContent: "center"
            }}>
              <Button variant="contained" component={RouterLink} to="/">
                {t('Go to Home')}
              </Button>
              <Button variant="outlined" onClick={() => navigate(-1)}>
                {t('Go Back')}
              </Button>
            </Stack>
          }
        />
      </Container>
    </Page>
  );
}
