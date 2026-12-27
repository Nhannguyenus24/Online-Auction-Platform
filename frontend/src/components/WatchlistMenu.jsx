import { Link as RouterLink } from 'react-router-dom';
import { useSnackbar } from 'notistack';
import { Box, Divider, IconButton, Link, Popover, Skeleton, Stack, Typography } from '@mui/material';
import { Delete } from '@mui/icons-material';
import ProductImage from './ProductImage';
import { useTranslation } from '../i18n/useTranslation';
import { watchlistApi } from '../services/watchlistApi';
import { formatPrice } from '../utils/formatNumber';
import { getProductImage } from '../utils/product';

/** Preview of saved products. Removing one refreshes the header through the watchlist event. */
const WatchlistMenu = ({ anchorEl, open, onClose, items, itemCount, loading, showFullLink }) => {
  const { t } = useTranslation();
  const { enqueueSnackbar } = useSnackbar();

  const handleRemove = async (productId) => {
    try {
      await watchlistApi.removeFromWatchlist(productId);
      enqueueSnackbar(t('Removed from your watchlist'), { variant: 'info' });
    } catch {
      enqueueSnackbar(t('Failed to update watchlist'), { variant: 'error' });
    }
  };

  return (
    <Popover
      anchorEl={anchorEl}
      open={open}
      onClose={onClose}
      transformOrigin={{ horizontal: 'right', vertical: 'top' }}
      anchorOrigin={{ horizontal: 'right', vertical: 'bottom' }}
      slotProps={{ paper: { sx: { mt: 1, width: 360, maxHeight: 450 } } }}
    >
      <Typography
        variant="h6"
        component="p"
        sx={{
          fontWeight: "bold",
          px: 2,
          py: 1.5
        }}>
        {t('Watchlist')} ({itemCount})
      </Typography>
      <Divider />
      {loading ? (
        <Box sx={{ p: 2 }}>
          <Skeleton height={60} />
          <Skeleton height={60} />
        </Box>
      ) : items.length === 0 ? (
        <Typography
          variant="body2"
          sx={{
            color: "text.secondary",
            p: 4,
            textAlign: 'center'
          }}>
          {t('Your watchlist is empty')}
        </Typography>
      ) : (
        items.map((item) => (
          <Stack
            key={item.id}
            direction="row"
            spacing={2}
            sx={{
              alignItems: "center",
              px: 2,
              py: 1.5
            }}>
            <ProductImage src={getProductImage(item)} sx={{ width: 56, height: 56, borderRadius: 1 }} />
            <Box sx={{ flexGrow: 1, minWidth: 0 }}>
              <Link
                component={RouterLink}
                to={`/product/${item.id}`}
                onClick={onClose}
                underline="hover"
                variant="body2"
                noWrap
                sx={{
                  color: "text.primary",
                  fontWeight: 600,
                  display: 'block'
                }}>
                {item.title}
              </Link>
              <Typography variant="body2" color="primary" sx={{
                fontWeight: "bold"
              }}>
                {formatPrice(item.currentPrice || item.price || 0)}
              </Typography>
            </Box>
            <IconButton
              size="small"
              color="error"
              onClick={() => handleRemove(item.id)}
              aria-label={t('Remove {title} from watchlist', { title: item.title })}
            >
              <Delete fontSize="small" />
            </IconButton>
          </Stack>
        ))
      )}
      {showFullLink && items.length > 0 && (
        <>
          <Divider />
          <Box sx={{ p: 1.5, textAlign: 'center' }}>
            <Link component={RouterLink} to="/bidder/watchlist" onClick={onClose} variant="body2" sx={{
              fontWeight: "bold"
            }}>
              {t('View Full Watchlist')}
            </Link>
          </Box>
        </>
      )}
    </Popover>
  );
};

export default WatchlistMenu;
