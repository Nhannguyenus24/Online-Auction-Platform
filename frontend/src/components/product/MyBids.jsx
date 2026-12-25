import { useCallback, useEffect, useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import { Chip, Link, Skeleton, Table, TableBody, TableCell, TableHead, TableRow } from '@mui/material';
import EmptyState from '../EmptyState';
import ErrorState from '../ErrorState';
import ResponsiveTable from '../ResponsiveTable';
import { useTranslation } from '../../i18n/useTranslation';
import { bidderApi } from '../../services/bidderApi';
import { formatPrice } from '../../utils/formatNumber';
import { fVNDateTime } from '../../utils/formatTime';

const getResult = (bid) => {
  const ended = String(bid.productStatus).toLowerCase() === 'ended';
  if (bid.isWinning) return { label: ended ? 'Won' : 'Leading', color: 'success' };
  return ended ? { label: 'Lost', color: 'default' } : { label: 'Outbid', color: 'warning' };
};

const MyBids = () => {
  const { t } = useTranslation();
  const [state, setState] = useState({ loading: true, items: [], error: '' });

  const load = useCallback(
    () =>
      bidderApi
        .getBiddingHistory(1, 20, 'all')
        .then((response) => setState({ loading: false, items: response.data || [], error: '' }))
        .catch(() => setState({ loading: false, items: [], error: 'Failed to load bid history' })),
    []
  );

  useEffect(() => {
    load();
  }, [load]);

  if (state.loading) return <Skeleton height={160} />;
  if (state.error) return <ErrorState message={state.error} onRetry={load} />;
  if (state.items.length === 0) return <EmptyState title={t("You haven't placed any bids yet")} />;

  return (
    <ResponsiveTable>
      <Table>
        <TableHead>
          <TableRow>
            <TableCell>{t('Product')}</TableCell>
            <TableCell>{t('Your Bid')}</TableCell>
            <TableCell>{t('Current Price')}</TableCell>
            <TableCell>{t('Status')}</TableCell>
            <TableCell>{t('Bid Date')}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {state.items.map((bid) => {
            const result = getResult(bid);
            return (
              <TableRow key={bid.bidId}>
                <TableCell>
                  <Link component={RouterLink} to={`/product/${bid.productId}`} underline="hover">
                    {bid.productTitle}
                  </Link>
                </TableCell>
                <TableCell data-label={t('Your Bid')}>{formatPrice(bid.bidAmount)}</TableCell>
                <TableCell data-label={t('Current Price')}>{formatPrice(bid.currentPrice)}</TableCell>
                <TableCell data-label={t('Status')}>
                  <Chip label={t(result.label)} color={result.color} size="small" />
                </TableCell>
                <TableCell data-label={t('Bid Date')}>{fVNDateTime(bid.bidCreatedAt)}</TableCell>
              </TableRow>
            );
          })}
        </TableBody>
      </Table>
    </ResponsiveTable>
  );
};

export default MyBids;
