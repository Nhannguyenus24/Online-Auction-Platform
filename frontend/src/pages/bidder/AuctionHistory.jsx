import { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Box,
  Container,
  Typography,
  Card,
  CardContent,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  Paper,
  Chip,
  Avatar,
  IconButton,
  Tabs,
  Tab,
  CircularProgress,
  Stack,
  Button,
  Pagination,
  Select,
  MenuItem,
  FormControl,
  InputLabel,
} from '@mui/material';
import {
  History,
  Visibility,
  CheckCircle,
  Cancel,
  AccessTime,
  EmojiEvents,
  Gavel
} from '@mui/icons-material';
import Countdown from '../../components/Countdown';
import Page from '../../components/Page';
import ResponsiveTable from '../../components/ResponsiveTable';
import ProductImage from '../../components/ProductImage';
import StatusChip from '../../components/StatusChip';
import { formatPrice } from '../../utils/formatNumber';
import { fVNDate, normalizeTimestamp } from '../../utils/formatTime';
import { bidderApi } from '../../services/bidderApi';
import { useTranslation } from '../../i18n/useTranslation';

const BidderAuctionHistoryPage = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [tabValue, setTabValue] = useState(0); // 0: All, 1: Active, 2: Ended, 3: Won
  const [loading, setLoading] = useState(false);
  const [allBiddingHistory, setAllBiddingHistory] = useState([]); // All data from API
  const [wonItems, setWonItems] = useState([]);
  const [pagination, setPagination] = useState({
    currentPage: 1,
    currentSize: 10,
    totalPages: 1,
    totalItems: 0,
    hasNext: false,
    hasPrevious: false,
  });
  const [pageSize, setPageSize] = useState(10);

  useEffect(() => {
    const fetchData = async () => {
      setLoading(true);
      try {
        // Fetch all data (fetch large limit to get all data for client-side filtering)
        const [biddingRes, wonRes] = await Promise.all([
          bidderApi.getBiddingHistory(1, 1000, 'all'), // Get all data
          bidderApi.getWonItems(1, 1000),
        ]);
        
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
          bidDate: normalizeTimestamp(bid.bidCreatedAt), // Normalize timestamp from backend
          bidCount: 0, // Not available in API response
          condition: null, // Not available in API response
          productStatus: bid.productStatus,
        }));
        
        // Map won items to simple format with productId
        const mappedWonItems = (wonRes.data || []).map((item) => ({
          productId: item.productId,
        }));
        
        setAllBiddingHistory(mappedBids);
        setWonItems(mappedWonItems);
      } catch (err) {
        console.error('Error fetching auction history:', err);
      } finally {
        setLoading(false);
      }
    };

    fetchData();
  }, []);

  // The clock wins over a stale "active" status from the server
  const getStatus = (bid) => {
    const status = bid.productStatus?.toLowerCase() || 'active';
    return status === 'active' && normalizeTimestamp(bid.endTime) <= new Date() ? 'ended' : status;
  };

  // Check if a bid is won (user won the auction for this product)
  const isWon = (bid) => {
    // A bid is "won" ONLY if:
    // 1. Auction has actually ended (endTime <= now)
    // 2. AND this specific bid is the winning bid (isHighestBidder = true)
    
    // Check if auction has actually ended by comparing endTime
    const endTime = normalizeTimestamp(bid.endTime);
    const now = new Date();
    const isActuallyEnded = endTime <= now;
    
    // Only consider "won" if auction has actually ended AND user is the highest bidder
    // Active products cannot be "won" - they are still ongoing
    if (isActuallyEnded && bid.isHighestBidder) {
      return true;
    }
    
    // Fallback: check if product is in wonItems list from API
    // But still require that the auction has actually ended
    const wonProductIds = new Set(wonItems.map((item) => item.productId));
    if (wonProductIds.has(bid.productId) && isActuallyEnded && bid.isHighestBidder) {
      return true;
    }
    
    return false;
  };

  // Helper function to check if auction has actually ended
  const isActuallyEnded = (bid) => {
    const endTime = normalizeTimestamp(bid.endTime);
    const now = new Date();
    return endTime <= now;
  };

  // Get filtered bids based on tab
  const getFilteredBids = () => {
    switch (tabValue) {
      case 1: // Active - Products that are still ongoing (not ended)
        return allBiddingHistory.filter((bid) => {
          // Check if auction has actually ended by endTime
          return !isActuallyEnded(bid);
        });
      case 2: // Ended - Products that have ended but user did NOT win
        return allBiddingHistory.filter((bid) => {
          // Check if auction has actually ended
          return isActuallyEnded(bid) && !isWon(bid);
        });
      case 3: // Won - Only the winning bids where user won the auction
        return allBiddingHistory.filter((bid) => isWon(bid));
      default: // All - Show all bids
        return allBiddingHistory;
    }
  };

  const allFilteredBids = getFilteredBids();

  // Update pagination when filtered data or page size changes
  useEffect(() => {
    // Helper function to check if auction has actually ended
    const isActuallyEndedBid = (bid) => {
      const endTime = normalizeTimestamp(bid.endTime);
      const now = new Date();
      return endTime <= now;
    };
    
    // Helper function to check if bid is won
    const isWonBid = (bid) => {
      // Only consider "won" if auction has actually ended AND user is the highest bidder
      if (isActuallyEndedBid(bid) && bid.isHighestBidder) {
        return true;
      }
      
      // Fallback: check if product is in wonItems list from API
      // But still require that the auction has ended
      const wonProductIds = new Set(wonItems.map((item) => item.productId));
      if (wonProductIds.has(bid.productId) && isActuallyEndedBid(bid) && bid.isHighestBidder) {
        return true;
      }
      
      return false;
    };
    
    let filteredBids;
    
    switch (tabValue) {
      case 1: // Active - Products that are still ongoing (not ended)
        filteredBids = allBiddingHistory.filter((bid) => !isActuallyEndedBid(bid));
        break;
      case 2: // Ended - Products that have ended but user did NOT win
        filteredBids = allBiddingHistory.filter((bid) => isActuallyEndedBid(bid) && !isWonBid(bid));
        break;
      case 3: // Won - Only the winning bids where user won the auction
        filteredBids = allBiddingHistory.filter((bid) => isWonBid(bid));
        break;
      default: // All
        filteredBids = allBiddingHistory;
    }
    
    const totalItems = filteredBids.length;
    const totalPages = Math.ceil(totalItems / pageSize) || 1;
    // Ensure current page is valid (not greater than total pages)
    const currentPage = Math.min(pagination.currentPage, totalPages) || 1;
    const startIndex = (currentPage - 1) * pageSize;
    const endIndex = startIndex + pageSize;
    const paginatedData = filteredBids.slice(startIndex, endIndex);

    setPagination({
      currentPage: currentPage,
      currentSize: paginatedData.length,
      totalPages: totalPages,
      totalItems: totalItems,
      hasNext: currentPage < totalPages,
      hasPrevious: currentPage > 1,
    });
  }, [allBiddingHistory, wonItems, tabValue, pageSize, pagination.currentPage]);

  // Get paginated bids
  const filteredBids = (() => {
    const startIndex = (pagination.currentPage - 1) * pageSize;
    const endIndex = startIndex + pageSize;
    return allFilteredBids.slice(startIndex, endIndex);
  })();

  const handlePageChange = (event, newPage) => {
    setPagination((prev) => ({ ...prev, currentPage: newPage }));
  };

  const handlePageSizeChange = (event) => {
    const newSize = parseInt(event.target.value, 10);
    setPageSize(newSize);
    setPagination((prev) => ({ ...prev, currentPage: 1 })); // Reset to first page
  };

  const handleTabChange = (event, newValue) => {
    setTabValue(newValue);
    setPagination((prev) => ({ ...prev, currentPage: 1 })); // Reset to first page when tab changes
  };

  return (
    <Page title={t('Auction History - Bidder Dashboard')}>
      <Container maxWidth="lg" sx={{ py: 4 }}>
        <Box sx={{ mb: 4 }}>
          <Typography variant="h4" component="h1" gutterBottom fontWeight={700}>
            {t('Auction History')}
          </Typography>
          <Typography variant="body2" color="text.secondary">
            {t('View your complete bidding history and track your auction activity')}
          </Typography>
        </Box>

        <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 3 }}>
          <Box
            sx={{
              p: 3,
              background: 'linear-gradient(135deg, #667eea 0%, #764ba2 100%)',
              color: 'white',
              borderRadius: '12px 12px 0 0',
            }}
          >
            <Typography variant="h5" fontWeight="bold" sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
              <History /> {t('Bidding History')}
            </Typography>
          </Box>

          <Box sx={{ borderBottom: 1, borderColor: 'divider' }}>
            <Tabs
              value={tabValue}
              onChange={handleTabChange}
              variant="scrollable"
              scrollButtons="auto"
              sx={{
                px: 3,
                '& .MuiTab-root': {
                  textTransform: 'none',
                  fontWeight: 600,
                },
              }}
            >
              <Tab
                label={
                  <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                    <Gavel /> {t('All (')}{allBiddingHistory.length})
                  </Box>
                }
              />
               <Tab
                 label={
                   <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                     <AccessTime /> {t('Active (')}{allBiddingHistory.filter((bid) => {
                       const endTime = normalizeTimestamp(bid.endTime);
                       const now = new Date();
                       return endTime > now; // Still ongoing
                     }).length})
                   </Box>
                 }
               />
               <Tab
                 label={
                   <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                     <Cancel /> {t('Ended (')}{allBiddingHistory.filter((bid) => {
                       const endTime = normalizeTimestamp(bid.endTime);
                       const now = new Date();
                       return endTime <= now && !isWon(bid); // Ended but not won
                     }).length})
                   </Box>
                 }
               />
               <Tab
                 label={
                   <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                     <EmojiEvents /> {t('Won (')}{allBiddingHistory.filter((bid) => isWon(bid)).length})
                   </Box>
                 }
               />
            </Tabs>
          </Box>

          <CardContent sx={{ p: 0 }}>
            {loading ? (
              <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
                <CircularProgress />
              </Box>
            ) : filteredBids.length === 0 ? (
              <Box sx={{ textAlign: 'center', py: 8, px: 3 }}>
                <History sx={{ fontSize: 64, color: 'grey.300', mb: 2 }} />
                <Typography variant="h6" color="text.secondary" gutterBottom>
                  {t('No Bidding History')}
                </Typography>
                <Typography variant="body2" color="text.secondary" sx={{ mb: 2 }}>
                  {tabValue === 1
                    ? t('You have no active bids at the moment.')
                    : tabValue === 2
                    ? t('You have no ended bids.')
                    : tabValue === 3
                    ? t('You have not won any auctions yet.')
                    : t('Start bidding on products to see your history here.')}
                </Typography>
                <Button variant="contained" onClick={() => navigate('/')}>
                  {t('Browse Products')}
                </Button>
              </Box>
            ) : (
              <ResponsiveTable>
                <Table>
                  <TableHead>
                    <TableRow sx={{ bgcolor: 'grey.50' }}>
                      <TableCell sx={{ fontWeight: 'bold', py: 2 }}>{t('Product')}</TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Your Bid')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Current Price')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Status')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Bid Date')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Time Left')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Actions')}
                      </TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {filteredBids.map((bid) => {
                      const status = getStatus(bid);
                      const endTime = normalizeTimestamp(bid.endTime);
                      const now = new Date();
                      const isEnded = bid.productStatus === 'ended' || endTime <= now;

                      return (
                        <TableRow
                          key={bid.id}
                          hover
                          sx={{
                            '&:hover': { bgcolor: 'action.hover' },
                            bgcolor: bid.isHighestBidder && !isEnded ? 'rgba(76, 175, 80, 0.04)' : 'inherit',
                          }}
                        >
                          <TableCell>
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                              <ProductImage
                                src={bid.image}
                                alt={bid.title}
                                sx={{
                                  width: 60,
                                  height: 60,
                                  objectFit: 'cover',
                                  borderRadius: 1.5,
                                  border: '1px solid',
                                  borderColor: 'divider',
                                }}
                              />
                              <Box>
                                <Typography variant="body2" fontWeight={600} sx={{ mb: 0.5 }}>
                                  {bid.title}
                                </Typography>
                                <Box sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}>
                                  {bid.condition && (
                                    <Chip
                                      label={bid.condition}
                                      size="small"
                                      color={bid.condition === 'New' ? 'success' : 'default'}
                                      sx={{ height: 20, fontSize: '0.7rem' }}
                                    />
                                  )}
                                </Box>
                              </Box>
                            </Box>
                          </TableCell>
                          <TableCell data-label={t('Your Bid')} align="center">
                            <Typography variant="body2" fontWeight={600} color="primary">
                              {formatPrice(bid.myBid)}
                            </Typography>
                          </TableCell>
                          <TableCell data-label={t('Current Price')} align="center">
                            <Typography
                              variant="body2"
                              fontWeight={600}
                              color={bid.isHighestBidder && !isEnded ? 'success.main' : 'text.primary'}
                            >
                              {formatPrice(bid.currentPrice)}
                            </Typography>
                            {bid.isHighestBidder && !isEnded && (
                              <Chip
                                label={t('Leading')}
                                size="small"
                                color="success"
                                sx={{ mt: 0.5, height: 18, fontSize: '0.65rem' }}
                              />
                            )}
                          </TableCell>
                          <TableCell data-label={t('Status')} align="center">
                            <StatusChip status={status} />
                          </TableCell>
                          <TableCell data-label={t('Bid Date')} align="center">
                            <Typography variant="caption" color="text.secondary">
                              {fVNDate(bid.bidDate)}
                            </Typography>
                          </TableCell>
                          <TableCell data-label={t('Time Left')} align="center">
                            <Countdown endTime={bid.endTime} />
                          </TableCell>
                          <TableCell data-label={t('Actions')} align="center">
                            <IconButton
                              size="small"
                              onClick={() => navigate(`/product/${bid.productId}`)}
                              title={t('View Product')}
                            >
                              <Visibility fontSize="small" />
                            </IconButton>
                          </TableCell>
                        </TableRow>
                      );
                    })}
                  </TableBody>
                </Table>
              </ResponsiveTable>
            )}

            {/* Pagination */}
            {!loading && filteredBids.length > 0 && (
              <Box
                sx={{
                  p: 3,
                  borderTop: 1,
                  borderColor: 'divider',
                  display: 'flex',
                  flexDirection: { xs: 'column', sm: 'row' },
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  gap: 2,
                }}
              >
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                  <Typography variant="body2" color="text.secondary">
                    {t('Showing')} {pagination.currentSize} {t('of')} {pagination.totalItems} {t('items')}
                  </Typography>
                  <FormControl size="small" sx={{ minWidth: 120 }}>
                    <InputLabel>{t('Page Size')}</InputLabel>
                    <Select
                      value={pageSize}
                      label={t('Page Size')}
                      onChange={handlePageSizeChange}
                    >
                      <MenuItem value={5}>5</MenuItem>
                      <MenuItem value={10}>10</MenuItem>
                      <MenuItem value={20}>20</MenuItem>
                      <MenuItem value={50}>50</MenuItem>
                    </Select>
                  </FormControl>
                </Box>

                <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                  <Typography variant="body2" color="text.secondary">
                    {t('Page')} {pagination.currentPage} {t('of')} {pagination.totalPages}
                  </Typography>
                  <Pagination
                    count={pagination.totalPages}
                    page={pagination.currentPage}
                    onChange={handlePageChange}
                    color="primary"
                    shape="rounded"
                    showFirstButton
                    showLastButton
                  />
                </Box>
              </Box>
            )}
          </CardContent>
        </Card>
      </Container>
    </Page>
  );
};

export default BidderAuctionHistoryPage;
