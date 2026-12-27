import { Box, Typography, Container } from '@mui/material';
import { useTranslation } from '../../i18n/useTranslation';

const SellerOrderListPage = () => {
  const { t } = useTranslation();
  return (
    <Container maxWidth="lg" sx={{ py: 4 }}>
      <Box>
        <Typography variant="h4" component="h1" gutterBottom>
          {t('Order Management')}
        </Typography>
        <Typography variant="body1" sx={{
          color: "text.secondary"
        }}>
          {t('Order list page is under development.')}
        </Typography>
      </Box>
    </Container>
  );
};

export default SellerOrderListPage;

