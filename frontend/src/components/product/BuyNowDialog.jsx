import { useState } from 'react';
import {
  Alert,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from '@mui/material';
import { ShoppingCart } from '@mui/icons-material';
import { useTranslation } from '../../i18n/useTranslation';
import { formatPrice } from '../../utils/formatNumber';

const BuyNowDialog = ({ product, onClose, onSubmit }) => {
  const { t } = useTranslation();
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');

  const handleConfirm = async () => {
    setSubmitting(true);
    setError('');
    try {
      await onSubmit();
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Failed to purchase product');
      setSubmitting(false);
    }
  };

  return (
    <Dialog open onClose={submitting ? undefined : onClose} maxWidth="xs" fullWidth aria-labelledby="buy-title">
      <DialogTitle id="buy-title">{t('Buy Now')}</DialogTitle>
      <DialogContent>
        <Stack spacing={2}>
          <Typography>{product.title}</Typography>
          <Typography variant="h4" component="p" color="primary" sx={{
            fontWeight: "bold"
          }}>
            {formatPrice(product.buyNowPrice)}
          </Typography>
          <Alert severity="info">
            {t('This ends the auction immediately and creates your order.')}
          </Alert>
          <Typography variant="body2" sx={{
            color: "text.secondary"
          }}>
            {t('Your positive reviews must be more than 4 times your negative reviews to use Buy Now.')}
          </Typography>
          {error && <Alert severity="error">{t(error)}</Alert>}
        </Stack>
      </DialogContent>
      <DialogActions sx={{ px: 3, pb: 2 }}>
        <Button onClick={onClose} disabled={submitting}>
          {t('Cancel')}
        </Button>
        <Button variant="contained" onClick={handleConfirm} disabled={submitting} startIcon={<ShoppingCart />}>
          {submitting ? t('Processing...') : t('Confirm Purchase')}
        </Button>
      </DialogActions>
    </Dialog>
  );
};

export default BuyNowDialog;
