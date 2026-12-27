import { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Container,
  Typography,
  Card,
  CardContent,
  Grid,
  CircularProgress,
  Tabs,
  Tab,
  TextField,
  InputAdornment,
  IconButton,
} from '@mui/material';
import {
  Gavel,
  EmojiEvents,
  TrendingUp,
  Search,
  Clear,
} from '@mui/icons-material';
import Page from '../../components/Page';
import StatCard from '../../components/StatCard';
import ProductCard from '../../components/ProductCard';
import { formatPrice } from '../../utils/formatNumber';
import { normalizeTimestamp } from '../../utils/formatTime';
import { bidderApi } from '../../services/bidderApi';
import { useTranslation } from '../../i18n/useTranslation';

const BidderHomePage = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [tabValue, setTabValue] = useState(0);
  const [searchQuery, setSearchQuery] = useState('');
  const [loading, setLoading] = useState({ active: false, won: false });
  const [activeBids, setActiveBids] = useState([]);
  const [wonItems, setWonItems] = useState([]);
  const [stats, setStats] = useState({
    activeBids: 0,
    wonItems: 0,
    totalSpent: 0,
  });

  useEffect(() => {
    const fetchData = async () => {
      // Fetch active bids (bidding history with future endTime)
      try {
        setLoading((prev) => ({ ...prev, active: true }));
        const biddingRes = await bidderApi.getBiddingHistory(1, 100, 'all');
        
        // Map API response to component format
        const mappedBids = (biddingRes.data || []).map((bid) => ({
          id: bid.bidId,
          productId: bid.productId,
          title: bid.productTitle,
          image: bid.productPrimaryImage,
          myBid: bid.bidAmount,
          currentPrice: bid.currentPrice,
          isHighestBidder: bid.isWinning,
          endTime: normalizeTimestamp(bid.productEndsAt), // Normalize timestamp from backend
          bidCount: null, // Not available in API response
          condition: null, // Not available in API response
          productStatus: bid.productStatus,
        }));
        
        // Filter active bids (not ended - check endTime actually)
        const activeBidsData = mappedBids.filter((bid) => {
          const endTime = normalizeTimestamp(bid.endTime);
          const now = new Date();
          // Only show bids where auction hasn't actually ended yet
          return endTime > now;
        });
        
        setActiveBids(activeBidsData);
        setStats((prev) => ({ ...prev, activeBids: activeBidsData.length }));
      } catch (err) {
        console.error('Error fetching active bids:', err);
      } finally {
        setLoading((prev) => ({ ...prev, active: false }));
      }

      // Fetch won items
      try {
        setLoading((prev) => ({ ...prev, won: true }));
        const wonRes = await bidderApi.getWonItems(1, 100);
        
        // Map API response to component format for won items
        const wonData = (wonRes.data || [])
          .map((item) => ({
            id: item.bidId,
            productId: item.productId,
            title: item.productTitle,
            image: item.productPrimaryImage,
            winningPrice: item.currentPrice, // Use currentPrice as winningPrice for won items
            currentPrice: item.currentPrice,
            isHighestBidder: item.isWinning,
            endTime: normalizeTimestamp(item.productEndsAt), // Normalize timestamp from backend
            bidCount: null, // Not available in API response
            condition: null, // Not available in API response
            status: item.productStatus, // For won items status display
          }))
          .filter((item) => {
            // Only show won items where:
            // 1. Auction has actually ended (endTime <= now)
            // 2. AND user is the highest bidder (isHighestBidder = true)
            // This ensures consistency with AuctionHistory page logic
            const endTime = normalizeTimestamp(item.endTime);
            const now = new Date();
            const isActuallyEnded = endTime <= now;
            
            // Only show items that have ended AND user is the highest bidder
            return isActuallyEnded && item.isHighestBidder;
          });
        
        setWonItems(wonData);
        setStats((prev) => ({
          ...prev,
          wonItems: wonData.length,
          totalSpent: wonData.reduce((sum, item) => sum + (item.winningPrice || item.currentPrice || 0), 0),
        }));
      } catch (err) {
        console.error('Error fetching won items:', err);
      } finally {
        setLoading((prev) => ({ ...prev, won: false }));
      }

    };

    fetchData();
  }, []);

  const handleTabChange = (event, newValue) => {
    setTabValue(newValue);
    setSearchQuery(''); // Reset search when switching tabs
  };

  // Filter products based on search query
  const filteredActiveBids = activeBids.filter((bid) =>
    bid.title.toLowerCase().includes(searchQuery.toLowerCase())
  );

  const filteredWonItems = wonItems.filter((item) =>
    item.title.toLowerCase().includes(searchQuery.toLowerCase())
  );

  // Bids carry no order id, and payment happens on the orders page
  const handleCompleteOrder = () => navigate('/bidder/orders');

  return (
    <Page title={t('Bidder Dashboard - Online Auction Platform')}>
      <Container maxWidth="lg" sx={{ py: 4 }}>
        {/* Header */}
        <Box sx={{ mb: 4 }}>
          <Typography variant="h4" component="h1" sx={{
            fontWeight: "bold"
          }}>
            {t('Bidder Dashboard')}
          </Typography>
          <Typography variant="body1" sx={{
            color: "text.secondary"
          }}>
            {t('Overview of your bidding activity and won items')}
          </Typography>
        </Box>

        {/* Statistics Cards */}
        <Grid container spacing={3} sx={{ mb: 4 }}>
          <Grid size={{ xs: 12, sm: 6, md: 4 }}>
            <StatCard
              title={t('Active Bids')}
              value={stats.activeBids}
              icon={<Gavel />}
              color="primary"
              simple
            />
          </Grid>
          <Grid size={{ xs: 12, sm: 6, md: 4 }}>
            <StatCard
              title={t('Won Items')}
              value={stats.wonItems}
              icon={<EmojiEvents />}
              color="success"
              simple
            />
          </Grid>
          <Grid size={{ xs: 12, sm: 6, md: 4 }}>
            <StatCard
              title={t('Total Spent')}
              value={formatPrice(stats.totalSpent)}
              icon={<TrendingUp />}
              color="info"
              simple
            />
          </Grid>
        </Grid>

        {/* Tabs */}
        <Card elevation={0} sx={{ mb: 3, border: '1px solid', borderColor: 'divider' }}>
          <Tabs
            value={tabValue}
            onChange={handleTabChange}
            variant="fullWidth"
            sx={{
              borderBottom: 1,
              borderColor: 'divider',
              '& .MuiTab-root': {
                textTransform: 'none',
                fontWeight: 600,
                fontSize: '1rem',
              },
            }}
          >
            <Tab
              icon={<Gavel />}
              iconPosition="start"
              label={t('Active Bids') + ` (${activeBids.length})`}
            />
            <Tab
              icon={<EmojiEvents />}
              iconPosition="start"
              label={t('Won Items') + ` (${wonItems.length})`}
            />
          </Tabs>

          <CardContent sx={{ p: 3 }}>
            {/* Search Bar */}
            <Box sx={{ mb: 3 }}>
              <TextField
                fullWidth
                placeholder={t(tabValue === 0 ? 'Search active bids...' : 'Search won items...')}
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                sx={{ maxWidth: 400 }}
                slotProps={{
                  input: {
                    startAdornment: (
                      <InputAdornment position="start">
                        <Search />
                      </InputAdornment>
                    ),
                    endAdornment: searchQuery && (
                      <InputAdornment position="end">
                        <IconButton size="small" onClick={() => setSearchQuery('')}>
                          <Clear />
                        </IconButton>
                      </InputAdornment>
                    ),
                  }
                }}
              />
            </Box>

            {/* Active Bids Tab */}
            {tabValue === 0 && (
              <Box>
                {loading.active ? (
                  <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
                    <CircularProgress />
                  </Box>
                ) : filteredActiveBids.length === 0 ? (
                  <Box sx={{ textAlign: 'center', py: 8 }}>
                    <Gavel sx={{ fontSize: 64, color: 'grey.300', mb: 2 }} />
                    <Typography variant="h6" gutterBottom sx={{
                      color: "text.secondary"
                    }}>
                      {searchQuery ? t('No bids found') : t('No Active Bids')}
                    </Typography>
                    <Typography variant="body2" sx={{
                      color: "text.secondary"
                    }}>
                      {searchQuery
                        ? t('Try adjusting your search query')
                        : t('Start bidding on products to see them here')}
                    </Typography>
                  </Box>
                ) : (
                  <Grid container spacing={3}>
                    {filteredActiveBids.map((bid) => (
                      <Grid size={{ xs: 12, sm: 6, md: 4, lg: 3 }} key={bid.id}>
                        <ProductCard product={bid} />
                      </Grid>
                    ))}
                  </Grid>
                )}
              </Box>
            )}

            {/* Won Items Tab */}
            {tabValue === 1 && (
              <Box>
                {loading.won ? (
                  <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
                    <CircularProgress />
                  </Box>
                ) : filteredWonItems.length === 0 ? (
                  <Box sx={{ textAlign: 'center', py: 8 }}>
                    <EmojiEvents sx={{ fontSize: 64, color: 'grey.300', mb: 2 }} />
                    <Typography variant="h6" gutterBottom sx={{
                      color: "text.secondary"
                    }}>
                      {searchQuery ? t('No items found') : t('No Won Items Yet')}
                    </Typography>
                    <Typography variant="body2" sx={{
                      color: "text.secondary"
                    }}>
                      {searchQuery
                        ? t('Try adjusting your search query')
                        : t('Keep bidding to win your first item!')}
                    </Typography>
                  </Box>
                ) : (
                  <Grid container spacing={3}>
                    {filteredWonItems.map((item) => (
                      <Grid size={{ xs: 12, sm: 6, md: 4, lg: 3 }} key={item.id}>
                        <ProductCard 
                          product={item} 
                          isWonItem 
                          onCompleteOrder={handleCompleteOrder}
                        />
                      </Grid>
                    ))}
                  </Grid>
                )}
              </Box>
            )}
          </CardContent>
        </Card>
      </Container>
    </Page>
  );
};

export default BidderHomePage;
