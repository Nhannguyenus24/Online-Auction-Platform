import { useCallback, useEffect, useState } from 'react';
import { Skeleton, Table, TableBody, TableCell, TableHead, TableRow } from '@mui/material';
import EmptyState from '../EmptyState';
import ErrorState from '../ErrorState';
import ResponsiveTable from '../ResponsiveTable';
import { useTranslation } from '../../i18n/useTranslation';
import { productApi } from '../../services/productApi';
import { formatPrice } from '../../utils/formatNumber';
import { fVNDateTime } from '../../utils/formatTime';

/** The signed-in user's bids on this product. */
const MyBids = ({ productId }) => {
  const { t } = useTranslation();
  const [state, setState] = useState({ loading: true, items: [], error: '' });

  const load = useCallback(
    () =>
      productApi
        .getProductBids(productId, 1, 100)
        .then((response) =>
          setState({ loading: false, items: (response.bids || []).filter((bid) => bid.isCurrentUser), error: '' })
        )
        .catch(() => setState({ loading: false, items: [], error: 'Failed to load bid history' })),
    [productId]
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
            <TableCell>{t('Your Bid')}</TableCell>
            <TableCell>{t('Bid Type')}</TableCell>
            <TableCell>{t('Bid Date')}</TableCell>
          </TableRow>
        </TableHead>
        <TableBody>
          {state.items.map((bid) => (
            <TableRow key={bid.id}>
              <TableCell data-label={t('Your Bid')}>{formatPrice(bid.amount)}</TableCell>
              <TableCell data-label={t('Bid Type')}>{t(bid.isAuto ? 'Auto Bid' : 'Manual Bid')}</TableCell>
              <TableCell data-label={t('Bid Date')}>{fVNDateTime(bid.createdAt)}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </ResponsiveTable>
  );
};

export default MyBids;
