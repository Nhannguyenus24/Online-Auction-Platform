import { Link as RouterLink } from 'react-router-dom';
import { Box, Button, Card, CardContent, Chip, Link, Typography } from '@mui/material';
import { Bolt, CheckCircle, Gavel, Visibility } from '@mui/icons-material';
import Countdown from './Countdown';
import ProductImage from './ProductImage';
import StatusChip from './StatusChip';
import { useTranslation } from '../i18n/useTranslation';
import { formatPrice } from '../utils/formatNumber';
import { getProductImage, isNewlyListed } from '../utils/product';

const ProductCard = ({
  product,
  isWonItem = false,
  showStatus = false,
  showViews = false,
  showWinner = false,
  onCompleteOrder,
}) => {
  const { t } = useTranslation();
  const views = product.views ?? product.viewsCount;
  const bidCount = product.bidCount ?? product.bidsCount;
  const endTime = product.endTime || product.endsAt;
  const isHighestBidder = Boolean(product.isHighestBidder || product.isWinning);
  const isWon = isWonItem && isHighestBidder;
  const isLeading = !isWonItem && isHighestBidder;

  return (
    <Card
      variant="outlined"
      sx={{
        height: '100%',
        display: 'flex',
        flexDirection: 'column',
        position: 'relative',
        borderColor: isLeading ? 'success.main' : undefined,
        transition: 'box-shadow 0.2s, border-color 0.2s',
        '&:hover, &:focus-within': { boxShadow: 4, borderColor: 'primary.main' },
      }}
    >
      <Box sx={{ position: 'relative', aspectRatio: '4 / 3', bgcolor: 'grey.50' }}>
        <ProductImage
          src={getProductImage(product)}
          sx={{ width: '100%', height: '100%', display: 'block' }}
        />
        <Box sx={{ position: 'absolute', top: 12, left: 12, display: 'flex', gap: 1 }}>
          {isNewlyListed(product.createdAt) && (
            <Chip icon={<Bolt />} label={t('New')} size="small" color="error" />
          )}
          {isWon && <Chip icon={<CheckCircle />} label={t('Won')} size="small" color="success" />}
        </Box>
        {bidCount !== null && bidCount !== undefined && (
          <Chip
            icon={<Gavel />}
            label={t('{n} bids', { n: bidCount })}
            size="small"
            sx={{ position: 'absolute', top: 12, right: 12, bgcolor: 'background.paper', fontWeight: 'bold' }}
          />
        )}
        {showStatus && product.status && (
          <StatusChip status={product.status} sx={{ position: 'absolute', bottom: 12, left: 12 }} />
        )}
      </Box>

      <CardContent sx={{ flexGrow: 1, display: 'flex', flexDirection: 'column' }}>
        {/* The link covers the whole card, so it works with keyboard and "open in new tab" */}
        <Link
          component={RouterLink}
          to={`/product/${product.productId || product.id}`}
          state={product.images ? { product } : undefined}
          underline="none"
          sx={{
            color: "text.primary",
            fontWeight: 600,
            lineHeight: 1.4,
            minHeight: '2.8em',
            mb: 1.5,
            overflow: 'hidden',
            display: '-webkit-box',
            WebkitLineClamp: 2,
            WebkitBoxOrient: 'vertical',
            '&::after': { content: '""', position: 'absolute', inset: 0, zIndex: 1 }
          }}>
          {product.title}
        </Link>

        <Box sx={{ mt: 'auto' }}>
          <Typography variant="body2" sx={{
            color: "text.secondary"
          }}>
            {isWonItem ? t('Winning Price') : t('Current Bid')}
          </Typography>
          <Typography variant="h6" component="p" color="primary" sx={{
            fontWeight: "bold"
          }}>
            {formatPrice(isWonItem ? product.winningPrice : product.currentPrice || product.winningPrice || 0)}
          </Typography>

          {bidCount > 0 && product.highestBidderMasked && (
            <Typography variant="caption" sx={{
              color: "text.secondary"
            }}>
              {t('Highest Bidder')}: <strong>{product.highestBidderMasked}</strong>
            </Typography>
          )}

          {!isWonItem && product.myBid && (
            <Box sx={{ mt: 0.5, display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
              <Typography variant="caption" sx={{
                color: "text.secondary"
              }}>
                {t('Your bid')}: {formatPrice(product.myBid)}
              </Typography>
              <Chip
                size="small"
                color={isHighestBidder ? 'success' : 'warning'}
                label={isHighestBidder ? t('Leading') : t('Outbid')}
              />
            </Box>
          )}

          {!isWonItem && (
            <Box
              sx={{
                mt: 1.5,
                pt: 1.5,
                borderTop: 1,
                borderColor: 'divider',
                display: 'flex',
                justifyContent: 'space-between',
              }}
            >
              <Countdown endTime={endTime} />
              {showViews && views !== undefined && (
                <Box
                  sx={{ display: 'flex', alignItems: 'center', gap: 0.5, color: 'text.secondary' }}
                  aria-label={t('{n} views', { n: views || 0 })}
                >
                  <Visibility sx={{ fontSize: 16 }} />
                  <Typography variant="caption">{views || 0}</Typography>
                </Box>
              )}
            </Box>
          )}

          {showWinner && product.winnerName && (
            <Typography
              variant="caption"
              sx={{
                color: "success.main",
                mt: 1,
                display: 'block'
              }}>
              {t('Winner')}: {product.winnerName}
            </Typography>
          )}

          {isWon && onCompleteOrder && (
            <Button
              variant="contained"
              size="small"
              fullWidth
              onClick={() => onCompleteOrder(product)}
              sx={{ mt: 1.5, position: 'relative', zIndex: 2 }}
            >
              {t('View Order')}
            </Button>
          )}
        </Box>
      </CardContent>
    </Card>
  );
};

export default ProductCard;
