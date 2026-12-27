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
  Chip,
  IconButton,
  CircularProgress,
  Button,
  Pagination,
  Tab,
  Tabs,
  Select,
  MenuItem,
  FormControl,
  InputLabel,
} from '@mui/material';
import {
  Gavel,
  Delete as DeleteIcon,
  Favorite as FavoriteIcon,
  Visibility,
} from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import Countdown from '../../components/Countdown';
import Page from '../../components/Page';
import ResponsiveTable from '../../components/ResponsiveTable';
import ProductImage from '../../components/ProductImage';
import ErrorState from '../../components/ErrorState';
import { formatPrice } from '../../utils/formatNumber';
import { getProductImage } from '../../utils/product';
import { watchlistApi } from '../../services/watchlistApi';
import { useTranslation } from '../../i18n/useTranslation';

const BidderWatchListPage = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [loading, setLoading] = useState(true);
  const { enqueueSnackbar } = useSnackbar();
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [watchList, setWatchList] = useState([]);
  const [pagination, setPagination] = useState({
    currentPage: 1,
    currentSize: 10,
    totalPages: 1,
    totalItems: 0,
    hasNext: false,
    hasPrevious: false,
  });
  const [pageSize, setPageSize] = useState(10);
  const [statusFilter, setStatusFilter] = useState('active'); // active, ended, all

  useEffect(() => {
    const fetchWatchList = async () => {
      try {
        setLoading(true);
        setError('');
        const response = await watchlistApi.getWatchlist(
          pagination.currentPage,
          pageSize,
          statusFilter
        );
        
        if (response.success) {
          setWatchList(response.data || []);
          // Update pagination from API response
          if (response.pageInfo) {
            setPagination({
              currentPage: response.pageInfo.currentPage || 1,
              currentSize: response.pageInfo.pageSize || response.data?.length || 0,
              totalPages: response.pageInfo.totalPages || 1,
              totalItems: response.pageInfo.totalItems || 0,
              hasNext: response.pageInfo.hasNext || false,
              hasPrevious: response.pageInfo.hasPrevious || false,
            });
          }
        }
      } catch (err) {
        console.error('Error fetching watch list:', err);
        setWatchList([]);
        setError('Failed to load your watchlist');
      } finally {
        setLoading(false);
      }
    };

    fetchWatchList();
  }, [pagination.currentPage, pageSize, statusFilter, attempt]);

  // Remove the old useEffect that recalculates pagination

  const handlePageChange = (event, newPage) => {
    setPagination((prev) => ({ ...prev, currentPage: newPage }));
  };

  const handlePageSizeChange = (event) => {
    const newSize = parseInt(event.target.value, 10);
    setPageSize(newSize);
    setPagination((prev) => ({ ...prev, currentPage: 1 })); // Reset to first page
  };

  const handleRemoveFromWatchList = async (productId, event) => {
    event.stopPropagation();
    try {
      await watchlistApi.removeFromWatchlist(productId);
      // Remove from local state
      setWatchList((prev) => prev.filter((item) => item.id !== productId));
      enqueueSnackbar(t('Removed from your watchlist'), { variant: 'info' });
      // Update total items count
      setPagination((prev) => ({
        ...prev,
        totalItems: Math.max(0, prev.totalItems - 1),
      }));
    } catch (error) {
      console.error('Error removing from watch list:', error);
      enqueueSnackbar(t('Failed to update watchlist'), { variant: 'error' });
    }
  };

  return (
    <Page title={t('Watchlist - Online Auction Platform')}>
      <Container maxWidth="lg" sx={{ py: 4 }}>
        <Box sx={{ mb: 4 }}>
          <Typography variant="h4" component="h1" gutterBottom sx={{
            fontWeight: 700
          }}>
            {t('My Watchlist')}
          </Typography>
          <Typography variant="body2" sx={{
            color: "text.secondary"
          }}>
            {t('Products you\'ve saved for later')}
          </Typography>
        </Box>

        <Card elevation={0} sx={{ border: '1px solid', borderColor: 'divider', borderRadius: 3 }}>
          <Box
            sx={{
              p: 3,
              background: 'linear-gradient(135deg, #f093fb 0%, #f5576c 100%)',
              color: 'white',
              borderRadius: '12px 12px 0 0',
            }}
          >
            <Typography
              variant="h5"
              sx={{
                fontWeight: "bold",
                display: 'flex',
                alignItems: 'center',
                gap: 1
              }}>
              <FavoriteIcon /> {t('Watchlist (')}{pagination.totalItems})
            </Typography>
          </Box>

          <Tabs
            variant="scrollable"
            value={statusFilter}
            onChange={(event, value) => {
              setStatusFilter(value);
              setPagination((prev) => ({ ...prev, currentPage: 1 }));
            }}
            sx={{ px: 2, borderBottom: 1, borderColor: 'divider' }}
          >
            <Tab value="active" label={t('Active')} />
            <Tab value="ended" label={t('Ended')} />
            <Tab value="all" label={t('All')} />
          </Tabs>

          <CardContent sx={{ p: 0 }}>
            {error && !loading ? (
              <ErrorState message={error} onRetry={() => setAttempt((n) => n + 1)} sx={{ m: 2 }} />
            ) : loading ? (
              <Box sx={{ display: 'flex', justifyContent: 'center', py: 8 }}>
                <CircularProgress />
              </Box>
            ) : watchList.length === 0 ? (
              <Box sx={{ textAlign: 'center', py: 8, px: 3 }}>
                <FavoriteIcon sx={{ fontSize: 64, color: 'grey.300', mb: 2 }} />
                <Typography variant="h6" gutterBottom sx={{
                  color: "text.secondary"
                }}>
                  {t('Your watchlist is empty')}
                </Typography>
                <Typography
                  variant="body2"
                  sx={{
                    color: "text.secondary",
                    mb: 2
                  }}>
                  {t('Start exploring products and add them to your watchlist to keep track of auctions you\'re interested in.')}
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
                        {t('Current Price')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Buy Now Price')}
                      </TableCell>
                      <TableCell align="center" sx={{ fontWeight: 'bold', py: 2 }}>
                        {t('Bids')}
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
                    {watchList.map((product) => {
                      return (
                        <TableRow
                          key={product.id}
                          hover
                          sx={{
                            '&:hover': { bgcolor: 'action.hover' },
                            cursor: 'pointer',
                          }}
                          onClick={() => navigate(`/product/${product.id}`)}
                        >
                          <TableCell>
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                              <ProductImage
                                src={getProductImage(product)}
                                alt={product.title}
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
                                <Typography
                                  variant="body2"
                                  sx={{
                                    fontWeight: 600,
                                    mb: 0.5
                                  }}>
                                  {product.title}
                                </Typography>
                                <Box sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}>
                                  {product.condition && (
                                    <Chip
                                      label={product.condition}
                                      size="small"
                                      color={product.condition === 'New' ? 'success' : 'default'}
                                      sx={{ height: 20, fontSize: '0.7rem' }}
                                    />
                                  )}
                                </Box>
                              </Box>
                            </Box>
                          </TableCell>
                          <TableCell data-label={t('Current Price')} align="center">
                            <Typography variant="body2" color="primary" sx={{
                              fontWeight: 600
                            }}>
                              {formatPrice(product.currentPrice)}
                            </Typography>
                          </TableCell>
                          <TableCell data-label={t('Buy Now Price')} align="center">
                            {product.buyNowPrice ? (
                              <Typography
                                variant="body2"
                                sx={{
                                  fontWeight: 600,
                                  color: "success.main"
                                }}>
                                {formatPrice(product.buyNowPrice)}
                              </Typography>
                            ) : (
                              <Typography variant="caption" sx={{
                                color: "text.secondary"
                              }}>
                                N/A
                              </Typography>
                            )}
                          </TableCell>
                          <TableCell data-label={t('Bids')} align="center">
                            <Chip
                              icon={<Gavel sx={{ fontSize: 12 }} />}
                              label={product.bidsCount || product.bidCount || 0}
                              size="small"
                              sx={{ height: 20, fontSize: '0.7rem' }}
                            />
                          </TableCell>
                          <TableCell data-label={t('Time Left')} align="center">
                            <Countdown endTime={product.endsAt || product.endTime} />
                          </TableCell>
                          <TableCell data-label={t('Actions')} align="center">
                            <Box sx={{ display: 'flex', gap: 1, justifyContent: 'center' }}>
                              <IconButton
                                size="small"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  navigate(`/product/${product.id}`);
                                }}
                                title={t('View Product')}
                              >
                                <Visibility fontSize="small" />
                              </IconButton>
                              <IconButton
                                size="small"
                                color="error"
                                onClick={(e) => handleRemoveFromWatchList(product.id, e)}
                                title={t('Remove from watchlist')}
                              >
                                <DeleteIcon fontSize="small" />
                              </IconButton>
                            </Box>
                          </TableCell>
                        </TableRow>
                      );
                    })}
                  </TableBody>
                </Table>
              </ResponsiveTable>
            )}

            {/* Pagination */}
            {!loading && watchList.length > 0 && (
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
                  <Typography variant="body2" sx={{
                    color: "text.secondary"
                  }}>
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
                  <Typography variant="body2" sx={{
                    color: "text.secondary"
                  }}>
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

export default BidderWatchListPage;
