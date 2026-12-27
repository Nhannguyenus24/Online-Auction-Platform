import { useRef, useState } from 'react';
import { Link as RouterLink, useLocation, useNavigate, useParams } from 'react-router-dom';
import {
  Alert,
  Avatar,
  Box,
  Breadcrumbs,
  Button,
  Card,
  CardContent,
  Container,
  Divider,
  IconButton,
  Link,
  Paper,
  Skeleton,
  Stack,
  Tab,
  Tabs,
  Tooltip,
  Typography,
} from '@mui/material';
import { Favorite, FavoriteBorder, Gavel, LockOutlined, NavigateNext, ShoppingCart, ThumbDown, ThumbUp } from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import Countdown from '../components/Countdown';
import EmptyState from '../components/EmptyState';
import ErrorState from '../components/ErrorState';
import Page from '../components/Page';
import StatusChip from '../components/StatusChip';
import BidDialog from '../components/product/BidDialog';
import BidStatus from '../components/product/BidStatus';
import BuyNowDialog from '../components/product/BuyNowDialog';
import Description from '../components/product/Description';
import ImageGallery from '../components/product/ImageGallery';
import MyBids from '../components/product/MyBids';
import Questions from '../components/product/Questions';
import RelatedProducts from '../components/product/RelatedProducts';
import TopBidders from '../components/product/TopBidders';
import { useAuction } from '../hooks/useAuction';
import { useAuth } from '../hooks/useAuth';
import { useCountdown } from '../hooks/useCountdown';
import { useNow } from '../hooks/useNow';
import { useTranslation } from '../i18n/useTranslation';
import { productApi } from '../services/productApi';
import { watchlistApi } from '../services/watchlistApi';
import { formatNumber, formatPrice } from '../utils/formatNumber';
import { fVNDateTime } from '../utils/formatTime';
import { getMinimumBid } from '../utils/product';
import { loginPathFor } from '../utils/returnTo';

const LoadingView = () => (
  <Container maxWidth="xl" sx={{ py: 4 }}>
    <Box sx={{ display: 'grid', gap: 3, gridTemplateColumns: { xs: '1fr', md: '3fr 2fr' } }}>
      <Skeleton variant="rounded" height={420} />
      <Box>
        <Skeleton height={48} />
        <Skeleton width="60%" />
        <Skeleton variant="rounded" height={180} sx={{ mt: 2 }} />
      </Box>
    </Box>
  </Container>
);

const Stat = ({ label, value }) => (
  <Box>
    <Typography variant="body2" sx={{
      color: "text.secondary"
    }}>
      {label}
    </Typography>
    <Typography sx={{
      fontWeight: "bold"
    }}>{value}</Typography>
  </Box>
);

const getBidStatus = (product, bidders, userId) => {
  if (!userId) return null;
  const rank = bidders.findIndex((bidder) => String(bidder.id) === String(userId));
  if (rank === 0) return 'leading';
  if (rank > 0) return 'outbid';
  return bidders.length === 0 && product.isUserHighestBidder ? 'leading' : null;
};

const ProductView = ({ product, bidders, user, isAuthenticated, refresh, setProduct }) => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const { enqueueSnackbar } = useSnackbar();
  const now = useNow();
  const countdown = useCountdown(product.endTime);
  const { text: startsIn } = useCountdown(product.startTime);
  const [dialog, setDialog] = useState(null); // 'bid' | 'buy' | null
  const [tab, setTab] = useState('bidders');
  const [watchlisted, setWatchlisted] = useState(product.isInWatchlist);
  const [savingWatchlist, setSavingWatchlist] = useState(false);
  const [orderCreated, setOrderCreated] = useState(false);
  const bidRequest = useRef({});

  const isSeller = isAuthenticated && String(product.sellerId) === String(user?.id);
  const isBidder = user?.roleName?.toLowerCase() === 'bidder';
  const isEnded = product.status !== 'active' || countdown.isEnded;
  const notStarted = Boolean(product.startTime) && product.startTime.getTime() > now;
  const canBid = !isSeller && !isEnded && !notStarted;
  // Once bids reach the Buy Now price there is no valid bid left to place
  const canPlaceBid = canBid && (!product.buyNowPrice || getMinimumBid(product) <= product.buyNowPrice);
  const bidStatus = getBidStatus(product, bidders, user?.id);

  // Ask visitors to sign in, then bring them back here
  const requireLogin = (action) => () => {
    if (isAuthenticated) action();
    else navigate(loginPathFor(location), { state: location.state });
  };

  const handleBid = async (amount, confirmed) => {
    // One id per amount, kept for retries: the server recognises a bid it already has
    if (bidRequest.current.amount !== amount) {
      bidRequest.current = { amount, id: crypto.randomUUID() };
    }
    const { isHighestBidder } = await productApi.placeBid(product.id, amount, {
      requestId: bidRequest.current.id,
      confirmed,
    });
    bidRequest.current = {};
    setDialog(null);
    if (isHighestBidder) {
      enqueueSnackbar(t('Your maximum bid of {price} was placed', { price: formatPrice(amount) }), {
        variant: 'success',
      });
    } else {
      enqueueSnackbar(t('Your bid was placed, but someone else has a higher maximum.'), { variant: 'warning' });
    }
    await refresh();
  };

  const handleBuyNow = async () => {
    await productApi.buyNowProduct(product.id);
    setDialog(null);
    setOrderCreated(true);
    enqueueSnackbar(t('Purchase confirmed. Your order was created.'), { variant: 'success' });
    if (isBidder) navigate('/bidder/orders');
    else await refresh();
  };

  const handleWatchlist = async () => {
    const next = !watchlisted;
    setSavingWatchlist(true);
    try {
      if (next) await watchlistApi.addToWatchlist(Number(product.id));
      else await watchlistApi.removeFromWatchlist(Number(product.id));
      setWatchlisted(next);
      enqueueSnackbar(t(next ? 'Added to your watchlist' : 'Removed from your watchlist'), {
        variant: next ? 'success' : 'info',
      });
    } catch (err) {
      enqueueSnackbar(t(err.response?.data?.message || 'Failed to update watchlist'), { variant: 'error' });
    } finally {
      setSavingWatchlist(false);
    }
  };

  const bidButton = (props) => (
    <Button
      variant="contained"
      size="large"
      startIcon={<Gavel />}
      onClick={requireLogin(() => setDialog('bid'))}
      disabled={!canPlaceBid}
      {...props}
    >
      {t('Place Bid')}
    </Button>
  );

  const watchLabel = t(watchlisted ? 'Remove from watchlist' : 'Add to watchlist');
  const loginPrompt = (
    <EmptyState
      icon={<LockOutlined />}
      title={t('Sign in to see bids and questions')}
      action={
        <Button variant="contained" onClick={requireLogin(() => {})}>
          {t('Login')}
        </Button>
      }
    />
  );

  return (
    <Container maxWidth="xl" sx={{ py: { xs: 2, md: 4 }, pb: { xs: canBid ? 12 : 4, md: 4 } }}>
      <Breadcrumbs separator={<NavigateNext fontSize="small" />} sx={{ mb: 2 }}>
        <Link component={RouterLink} to="/" color="inherit" underline="hover">
          {t('Home')}
        </Link>
        {product.category && (
          <Link component={RouterLink} to={`/category/${product.category.id}`} color="inherit" underline="hover">
            {product.category.name}
          </Link>
        )}
        <Typography
          noWrap
          sx={{
            color: "text.primary",
            maxWidth: { xs: 180, md: 480 }
          }}>
          {product.title}
        </Typography>
      </Breadcrumbs>

      <Box
        sx={{
          display: 'grid',
          gap: 3,
          alignItems: 'start',
          gridTemplateColumns: { xs: 'minmax(0, 1fr)', md: 'minmax(0, 3fr) minmax(0, 2fr)' },
        }}
      >
        <ImageGallery images={product.images} title={product.title} />

        <Card variant="outlined">
          <CardContent sx={{ p: { xs: 2, md: 3 } }}>
            <Stack spacing={2.5}>
              <Stack
                direction="row"
                spacing={1}
                sx={{
                  justifyContent: "space-between",
                  alignItems: "flex-start"
                }}>
                <Box sx={{ minWidth: 0 }}>
                  <Typography
                    variant="h5"
                    component="h1"
                    gutterBottom
                    sx={{
                      fontWeight: "bold",
                      overflowWrap: 'anywhere'
                    }}>
                    {product.title}
                  </Typography>
                  <StatusChip status={countdown.isEnded && product.status === 'active' ? 'ended' : product.status} />
                </Box>
                {!isSeller && (
                  <Tooltip title={watchLabel}>
                    <span>
                      <IconButton
                        onClick={requireLogin(handleWatchlist)}
                        disabled={savingWatchlist}
                        color={watchlisted ? 'error' : 'default'}
                        aria-label={watchLabel}
                        aria-pressed={watchlisted}
                      >
                        {watchlisted ? <Favorite /> : <FavoriteBorder />}
                      </IconButton>
                    </span>
                  </Tooltip>
                )}
              </Stack>

              <Box>
                <Typography variant="body2" sx={{
                  color: "text.secondary"
                }}>
                  {t(isEnded ? 'Final Price' : 'Current Bid')}
                </Typography>
                <Typography variant="h4" component="p" color="primary" sx={{
                  fontWeight: "bold"
                }}>
                  {formatPrice(product.currentPrice)}
                </Typography>
                <Typography variant="body2" sx={{
                  color: "text.secondary"
                }}>
                  {t('Starting price')}: {formatPrice(product.startingPrice)}
                </Typography>
              </Box>

              <Box
                sx={{
                  p: 1.5,
                  borderRadius: 1,
                  bgcolor: countdown.isUrgent ? 'error.lighter' : 'grey.100',
                }}
              >
                {notStarted ? (
                  <Typography sx={{
                    fontWeight: "bold"
                  }}>
                    {t('Starts at {time}', { time: fVNDateTime(product.startTime) })} ({startsIn})
                  </Typography>
                ) : (
                  <Stack
                    direction="row"
                    spacing={1}
                    useFlexGap
                    sx={{
                      alignItems: "center",
                      flexWrap: "wrap"
                    }}>
                    <Typography variant="body2">{t('Time Left')}:</Typography>
                    <Countdown endTime={product.endTime} variant="body1" />
                  </Stack>
                )}
                {product.endTime && (
                  <Typography variant="caption" sx={{
                    color: "text.secondary"
                  }}>
                    {t('Ends at {time}', { time: fVNDateTime(product.endTime) })}
                    {product.isAutoExtend && !isEnded && ` · ${t('Late bids extend the auction')}`}
                  </Typography>
                )}
              </Box>

              {!isSeller && <BidStatus status={bidStatus} isEnded={isEnded} />}
              {orderCreated && <Alert severity="success">{t('Purchase confirmed. Your order was created.')}</Alert>}

              <Stack direction="row" spacing={3} useFlexGap sx={{
                flexWrap: "wrap"
              }}>
                <Stat label={t('Bids')} value={formatNumber(product.bidCount)} />
                <Stat label={t('Views')} value={formatNumber(product.viewCount)} />
                <Stat label={t('Bid Increment')} value={formatPrice(product.bidIncrement)} />
                {product.highestBidder && (
                  <Stat label={t('Highest Bidder')} value={product.highestBidder} />
                )}
              </Stack>

              {isSeller ? (
                <Alert severity="info">{t('This is your listing.')}</Alert>
              ) : (
                <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1.5}>
                  {bidButton({ fullWidth: true, sx: { display: { xs: 'none', md: 'inline-flex' } } })}
                  {product.buyNowPrice && (
                    <Button
                      variant="outlined"
                      size="large"
                      fullWidth
                      startIcon={<ShoppingCart />}
                      onClick={requireLogin(() => setDialog('buy'))}
                      disabled={!canBid}
                    >
                      {t('Buy Now')} · {formatPrice(product.buyNowPrice)}
                    </Button>
                  )}
                </Stack>
              )}

              <Divider />
              <Stack direction="row" spacing={2} sx={{
                alignItems: "center"
              }}>
                <Avatar src={product.seller.avatar} alt="" />
                <Box>
                  <Typography variant="body2" sx={{
                    color: "text.secondary"
                  }}>
                    {t('Seller')}
                  </Typography>
                  <Link
                    component={RouterLink}
                    to={`/user/${product.sellerId}`}
                    underline="hover"
                    sx={{
                      color: "text.primary",
                      fontWeight: 600
                    }}>
                    {product.seller.name || t('Unknown Seller')}
                  </Link>
                  <Stack direction="row" spacing={2} sx={{ mt: 0.5 }}>
                    <Stack direction="row" spacing={0.5} aria-label={t('{n} positive reviews', { n: product.seller.positiveReviews })} sx={{
                      alignItems: "center"
                    }}>
                      <ThumbUp fontSize="small" color="success" />
                      <Typography variant="body2">{product.seller.positiveReviews}</Typography>
                    </Stack>
                    <Stack direction="row" spacing={0.5} aria-label={t('{n} negative reviews', { n: product.seller.negativeReviews })} sx={{
                      alignItems: "center"
                    }}>
                      <ThumbDown fontSize="small" color="error" />
                      <Typography variant="body2">{product.seller.negativeReviews}</Typography>
                    </Stack>
                  </Stack>
                </Box>
              </Stack>
            </Stack>
          </CardContent>
        </Card>
      </Box>

      <Stack spacing={3} sx={{ mt: 3 }}>
        <Description
          productId={product.id}
          html={product.description}
          isSeller={isSeller}
          onUpdated={(description) => setProduct((prev) => ({ ...prev, description }))}
        />

        <Card variant="outlined">
          {isAuthenticated ? (
            <>
              <Tabs
                value={tab}
                onChange={(event, value) => setTab(value)}
                variant="scrollable"
                allowScrollButtonsMobile
                sx={{ borderBottom: 1, borderColor: 'divider' }}
              >
                <Tab value="bidders" label={t('Top Bidders')} />
                <Tab value="questions" label={t('Questions & Answers')} />
                {!isSeller && <Tab value="mine" label={t('My Bid History')} />}
              </Tabs>
              <CardContent>
                {tab === 'bidders' && (
                  <TopBidders
                    productId={product.id}
                    bidders={bidders}
                    userId={user?.id}
                    isSeller={isSeller}
                    onChanged={refresh}
                  />
                )}
                {tab === 'questions' && <Questions productId={product.id} isSeller={isSeller} />}
                {tab === 'mine' && <MyBids productId={product.id} />}
              </CardContent>
            </>
          ) : (
            loginPrompt
          )}
        </Card>

        <RelatedProducts product={product} isAuthenticated={isAuthenticated} />
      </Stack>

      {/* Phone: price, time and bid button stay in reach */}
      {canBid && (
        <Paper
          elevation={8}
          square
          sx={{
            display: { xs: 'flex', md: 'none' },
            position: 'fixed',
            bottom: 0,
            left: 0,
            right: 0,
            zIndex: 'appBar',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 2,
            px: 2,
            pt: 1.5,
            pb: 'calc(12px + env(safe-area-inset-bottom))',
          }}
        >
          <Box sx={{ minWidth: 0 }}>
            <Typography color="primary" noWrap sx={{
              fontWeight: "bold"
            }}>
              {formatPrice(product.currentPrice)}
            </Typography>
            <Countdown endTime={product.endTime} />
          </Box>
          {bidButton({ sx: { flexShrink: 0 } })}
        </Paper>
      )}

      {dialog === 'bid' && (
        <BidDialog
          product={product}
          isLeading={bidStatus === 'leading'}
          onClose={() => setDialog(null)}
          onSubmit={handleBid}
        />
      )}
      {dialog === 'buy' && (
        <BuyNowDialog product={product} onClose={() => setDialog(null)} onSubmit={handleBuyNow} />
      )}
    </Container>
  );
};

function ProductDetailPage() {
  const { t } = useTranslation();
  const { id: productId } = useParams();
  const location = useLocation();
  const { user, isAuthenticated, isInitialized } = useAuth();
  const auction = useAuction({
    productId,
    isReady: isInitialized,
    isAuthenticated,
    preview: location.state?.product,
  });

  let content;
  if (auction.status === 'loading') {
    content = <LoadingView />;
  } else if (auction.status === 'needs-login') {
    content = (
      <EmptyState
        icon={<LockOutlined />}
        title={t('Sign in to view this product')}
        description={t('You will come straight back to this page.')}
        action={
          <Stack direction="row" spacing={2} sx={{
            justifyContent: "center"
          }}>
            <Button variant="contained" component={RouterLink} to={loginPathFor(location)}>
              {t('Login')}
            </Button>
            <Button variant="outlined" component={RouterLink} to="/search">
              {t('Browse all products')}
            </Button>
          </Stack>
        }
      />
    );
  } else if (auction.status === 'error') {
    content = (
      <Container maxWidth="sm" sx={{ py: 8 }}>
        <ErrorState message={auction.error} onRetry={auction.retry} />
        <Button component={RouterLink} to="/" sx={{ mt: 2 }}>
          {t('Go to Home')}
        </Button>
      </Container>
    );
  } else {
    content = (
      <ProductView
        key={auction.product.id}
        product={auction.product}
        bidders={auction.bidders}
        user={user}
        isAuthenticated={isAuthenticated}
        refresh={auction.refresh}
        setProduct={auction.setProduct}
      />
    );
  }

  return (
    <Page title={auction.status === 'ready' ? auction.product.title : t('Product')}>
      <Box sx={{ bgcolor: 'grey.50', minHeight: '100vh' }}>{content}</Box>
    </Page>
  );
}

export default ProductDetailPage;
