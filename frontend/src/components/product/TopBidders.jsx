import { useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import {
  Alert,
  Button,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  IconButton,
  Link,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TextField,
  Tooltip,
  Typography,
} from '@mui/material';
import { Block } from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import EmptyState from '../EmptyState';
import ResponsiveTable from '../ResponsiveTable';
import { useTranslation } from '../../i18n/useTranslation';
import { productApi } from '../../services/productApi';
import { formatPrice } from '../../utils/formatNumber';
import { fVNDateTime } from '../../utils/formatTime';

const TopBidders = ({ productId, bidders, userId, isSeller, onChanged }) => {
  const { t } = useTranslation();
  const { enqueueSnackbar } = useSnackbar();
  const [rejectedIds, setRejectedIds] = useState([]);
  const [target, setTarget] = useState(null);
  const [reason, setReason] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const handleReject = async () => {
    setSubmitting(true);
    try {
      await productApi.rejectBid(productId, target.id, reason.trim());
      setRejectedIds((prev) => [...prev, target.id]);
      setTarget(null);
      enqueueSnackbar(t('Bid rejected'), { variant: 'success' });
      onChanged();
    } catch (err) {
      enqueueSnackbar(t(err.response?.data?.message || err.message || 'Failed to reject bid'), {
        variant: 'error',
      });
    } finally {
      setSubmitting(false);
    }
  };

  if (bidders.length === 0) {
    return <EmptyState title={t('No bids yet')} description={isSeller ? '' : t('Be the first to bid!')} />;
  }

  return (
    <>
      <ResponsiveTable>
        <Table>
          <TableHead>
            <TableRow>
              <TableCell>{t('Rank')}</TableCell>
              <TableCell>{t('Bidder')}</TableCell>
              <TableCell>{t('Amount')}</TableCell>
              <TableCell>{t('Time')}</TableCell>
              {isSeller && <TableCell>{t('Actions')}</TableCell>}
            </TableRow>
          </TableHead>
          <TableBody>
            {bidders.map((bid, index) => {
              const rejected = rejectedIds.includes(bid.id);
              return (
                <TableRow
                  // Other bidders' ids are hidden (0) unless you are the seller
                  key={bid.id || `rank-${index}`}
                  sx={{ bgcolor: index === 0 ? 'success.lighter' : undefined, opacity: rejected ? 0.6 : 1 }}
                >
                  <TableCell data-label={t('Rank')}>
                    <Stack direction="row" spacing={1} sx={{
                      alignItems: "center"
                    }}>
                      <strong>#{index + 1}</strong>
                      {index === 0 && <Chip label={t('Leading')} color="success" size="small" />}
                    </Stack>
                  </TableCell>
                  <TableCell data-label={t('Bidder')}>
                    <span>
                      {isSeller ? (
                        <Link component={RouterLink} to={`/user/${bid.id}`} underline="hover">
                          {bid.name}
                        </Link>
                      ) : (
                        bid.name
                      )}{' '}
                      {String(bid.id) === String(userId) && (
                        <Chip label={t('You')} color="primary" size="small" />
                      )}
                      {rejected && <Chip label={t('Rejected')} color="error" size="small" />}
                    </span>
                  </TableCell>
                  <TableCell data-label={t('Amount')}>
                    <strong>{formatPrice(bid.amount)}</strong>
                  </TableCell>
                  <TableCell data-label={t('Time')}>{bid.time ? fVNDateTime(bid.time) : ''}</TableCell>
                  {isSeller && (
                    <TableCell data-label={t('Actions')}>
                      {!rejected && (
                        <Tooltip title={t('Reject Bid')}>
                          <IconButton
                            size="small"
                            color="error"
                            onClick={() => {
                              setReason('');
                              setTarget(bid);
                            }}
                            aria-label={t('Reject bid from {name}', { name: bid.name })}
                          >
                            <Block />
                          </IconButton>
                        </Tooltip>
                      )}
                    </TableCell>
                  )}
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </ResponsiveTable>

      <Dialog
        open={Boolean(target)}
        onClose={() => !submitting && setTarget(null)}
        maxWidth="xs"
        fullWidth
        aria-labelledby="reject-title"
      >
        <DialogTitle id="reject-title">{t('Reject Bid')}</DialogTitle>
        <DialogContent>
          <Alert severity="warning" sx={{ mb: 2 }}>
            {t('Are you sure you want to reject this bid? This action cannot be undone.')}
          </Alert>
          {target && (
            <Typography>
              {target.name} · <strong>{formatPrice(target.amount)}</strong>
            </Typography>
          )}
          <TextField
            fullWidth
            required
            multiline
            rows={3}
            label={t('Reason')}
            helperText={t('Please explain why you are rejecting this bid')}
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            slotProps={{ htmlInput: { maxLength: 500 } }}
            sx={{ mt: 2 }}
          />
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setTarget(null)} disabled={submitting}>
            {t('Cancel')}
          </Button>
          <Button variant="contained" color="error" onClick={handleReject} disabled={submitting || !reason.trim()}>
            {submitting ? t('Rejecting...') : t('Reject Bid')}
          </Button>
        </DialogActions>
      </Dialog>
    </>
  );
};

export default TopBidders;
