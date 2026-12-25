import { useState } from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from '@mui/material';
import Countdown from '../Countdown';
import MoneyField from '../MoneyField';
import { useTranslation } from '../../i18n/useTranslation';
import { formatPrice } from '../../utils/formatNumber';
import { getMinimumBid, validateBid } from '../../utils/product';

/** Mount only while open, so it always starts from the current minimum bid. */
const BidDialog = ({ product, onClose, onSubmit }) => {
  const { t } = useTranslation();
  const [amount, setAmount] = useState(String(getMinimumBid(product)));
  const [submitting, setSubmitting] = useState(false);
  const [serverError, setServerError] = useState('');

  const minimum = getMinimumBid(product);
  const problem = validateBid(Number(amount), product);
  const suggestions = [0, 1, 2]
    .map((step) => minimum + step * product.bidIncrement)
    .filter((value, index, all) => all.indexOf(value) === index)
    .filter((value) => !product.buyNowPrice || value <= product.buyNowPrice);

  const handleSubmit = async (event) => {
    event.preventDefault();
    if (problem || submitting) return;
    setSubmitting(true);
    setServerError('');
    try {
      await onSubmit(Number(amount));
    } catch (error) {
      setServerError(error.response?.data?.message || error.message || 'Failed to place bid');
      setSubmitting(false);
    }
  };

  return (
    <Dialog open onClose={submitting ? undefined : onClose} maxWidth="xs" fullWidth aria-labelledby="bid-title">
      <Box component="form" onSubmit={handleSubmit}>
        <DialogTitle id="bid-title">{t('Place a Bid')}</DialogTitle>
        <DialogContent>
          <Stack spacing={2.5}>
            <Stack direction="row" justifyContent="space-between" alignItems="flex-end">
              <Box>
                <Typography variant="body2" color="text.secondary">
                  {t('Current Bid')}
                </Typography>
                <Typography variant="h6" component="p">
                  {formatPrice(product.currentPrice)}
                </Typography>
              </Box>
              <Countdown endTime={product.endTime} variant="body2" />
            </Stack>
            <MoneyField
              autoFocus
              fullWidth
              label={t('Your Maximum Bid Amount')}
              value={amount}
              onChange={setAmount}
              disabled={submitting}
              error={Boolean(problem)}
              helperText={
                problem
                  ? t(problem.text, { price: formatPrice(problem.price) })
                  : t('Minimum bid: {price}', { price: formatPrice(minimum) })
              }
            />
            <Typography variant="body2" color="text.secondary">
              {t('We bid for you, only as much as needed to stay ahead, up to this amount.')}
            </Typography>
            {suggestions.length > 0 && (
              <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                {suggestions.map((value) => (
                  <Chip
                    key={value}
                    label={formatPrice(value)}
                    onClick={() => setAmount(String(value))}
                    disabled={submitting}
                    color="primary"
                    variant={Number(amount) === value ? 'filled' : 'outlined'}
                  />
                ))}
              </Stack>
            )}
            {serverError && <Alert severity="error">{t(serverError)}</Alert>}
          </Stack>
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2 }}>
          <Button onClick={onClose} disabled={submitting}>
            {t('Cancel')}
          </Button>
          <Button type="submit" variant="contained" disabled={Boolean(problem) || submitting}>
            {submitting
              ? t('Placing bid...')
              : problem
                ? t('Confirm Bid')
                : t('Bid {price}', { price: formatPrice(Number(amount)) })}
          </Button>
        </DialogActions>
      </Box>
    </Dialog>
  );
};

export default BidDialog;
