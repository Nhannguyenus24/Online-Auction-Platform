import { useState, useEffect } from 'react';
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
  Button,
  CircularProgress,
  Pagination,
  Alert,
  Avatar,
} from '@mui/material';
import {
  ShoppingBag,
  Payment,
  CheckCircle,
  Error as ErrorIcon,
  AccessTime,
  LocalShipping,
  Cancel,
  Inventory,
} from '@mui/icons-material';
import Page from '../../components/Page';
import ResponsiveTable from '../../components/ResponsiveTable';
import StatusChip from '../../components/StatusChip';
import { formatPrice } from '../../utils/formatNumber';
import { fVNDate, normalizeTimestamp } from '../../utils/formatTime';
import { orderApi } from '../../services/orderApi';
import { authApi } from '../../utils/api';
import PaymentModal from '../../components/PaymentModal';
import { useTranslation } from '../../i18n/useTranslation';

const BidderMyOrdersPage = () => {
  const { t } = useTranslation();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [orders, setOrders] = useState([]);
  const [page, setPage] = useState(1);
  const [pageSize] = useState(20);
  const [statusFilter] = useState('all');
  const [pageInfo, setPageInfo] = useState({
    currentPage: 1,
    pageSize: 20,
    totalItems: 0,
    totalPages: 1,
    hasNext: false,
    hasPrevious: false,
  });
  const [paymentModalOpen, setPaymentModalOpen] = useState(false);
  const [selectedOrder, setSelectedOrder] = useState(null);
  const [profile, setProfile] = useState(null);

  // Used to prefill the shipping form
  useEffect(() => {
    authApi
      .getProfile()
      .then((response) => setProfile(response.data?.profile || null))
      .catch((err) => console.error('Error fetching profile:', err));
  }, []);

  useEffect(() => {
    fetchOrders();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page, pageSize, statusFilter]);

  const fetchOrders = async () => {
    try {
      setLoading(true);
      setError(null);
      const response = await orderApi.getOrders(page, pageSize, statusFilter);
      if (response.success) {
        setOrders(response.orders || []);
        setPageInfo(response.pageInfo || {
          currentPage: page,
          pageSize: pageSize,
          totalItems: 0,
          totalPages: 1,
          hasNext: false,
          hasPrevious: false,
        });
      } else {
        throw new Error(response.message || 'Failed to fetch orders');
      }
    } catch (err) {
      console.error('Error fetching orders:', err);
      setError(err.response?.data?.message || err.message || 'Failed to load orders. Please try again.');
      setOrders([]);
    } finally {
      setLoading(false);
    }
  };

  const handlePayNow = (order) => {
    setSelectedOrder(order);
    setPaymentModalOpen(true);
  };

  const handlePaymentSuccess = async () => {
    setPaymentModalOpen(false);
    setSelectedOrder(null);
    // Refresh orders list
    await fetchOrders();
  };

  const handlePaymentError = (error) => {
    console.error('Payment error:', error);
    // Modal will handle error display
  };

  const handleCloseModal = () => {
    setPaymentModalOpen(false);
    setSelectedOrder(null);
  };

  if (loading && orders.length === 0) {
    return (
      <Page title={t('My Orders - Online Auction Platform')}>
        <Container maxWidth="lg" sx={{ py: 8 }}>
          <Box sx={{ display: 'flex', justifyContent: 'center' }}>
            <CircularProgress />
          </Box>
        </Container>
      </Page>
    );
  }

  return (
    <Page title={t('My Orders - Online Auction Platform')}>
      <Container maxWidth="lg" sx={{ py: 4 }}>
        {/* Header */}
        <Box sx={{ mb: 4 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 2, mb: 2 }}>
            <ShoppingBag sx={{ fontSize: 40, color: 'primary.main' }} />
            <Box>
              <Typography variant="h4" gutterBottom sx={{
                fontWeight: "bold"
              }}>
                {t('My Orders')}
              </Typography>
              <Typography variant="body2" sx={{
                color: "text.secondary"
              }}>
                {t('View and manage your orders')}
              </Typography>
            </Box>
          </Box>
        </Box>

        {error && (
          <Alert severity="error" sx={{ mb: 3 }} onClose={() => setError(null)}>
            {t(error)}
          </Alert>
        )}

        {/* Orders Table */}
        <Card>
          <CardContent>
            {orders.length === 0 ? (
              <Box sx={{ textAlign: 'center', py: 8 }}>
                <ShoppingBag sx={{ fontSize: 64, color: 'grey.400', mb: 2 }} />
                <Typography variant="h6" gutterBottom sx={{
                  color: "text.secondary"
                }}>
                  {t('No orders found')}
                </Typography>
                <Typography variant="body2" sx={{
                  color: "text.secondary"
                }}>
                  {t('You haven\'t placed any orders yet.')}
                </Typography>
              </Box>
            ) : (
              <>
                <ResponsiveTable>
                  <Table>
                    <TableHead>
                      <TableRow>
                        <TableCell>{t('Product')}</TableCell>
                        <TableCell>{t('Amount')}</TableCell>
                        <TableCell>{t('Date')}</TableCell>
                        <TableCell>{t('Payment Status')}</TableCell>
                        <TableCell>{t('Order Status')}</TableCell>
                        <TableCell align="right">{t('Actions')}</TableCell>
                      </TableRow>
                    </TableHead>
                    <TableBody>
                      {orders.map((order) => (
                        <TableRow key={order.id} hover>
                          <TableCell data-label={t('Product')}>
                            <Box sx={{ display: 'flex', alignItems: 'center', gap: 2 }}>
                              <Avatar
                                src={order.productImage || '/placeholder-image.svg'}
                                alt={order.productTitle}
                                variant="rounded"
                                sx={{ width: 50, height: 50 }}
                              />
                              <Box>
                                <Typography variant="body2" sx={{
                                  fontWeight: "bold"
                                }}>
                                  {order.productTitle || t('Unknown Product')}
                                </Typography>
                                <Typography variant="caption" sx={{
                                  color: "text.secondary"
                                }}>
                                  {t('Order #')}{order.id}
                                </Typography>
                              </Box>
                            </Box>
                          </TableCell>
                          <TableCell data-label={t('Amount')}>
                            <Typography variant="body2" color="primary" sx={{
                              fontWeight: 600
                            }}>
                              {formatPrice(order.amount)}
                            </Typography>
                          </TableCell>
                          <TableCell data-label={t('Date')}>
                            <Typography variant="body2">
                              {order.createdAt ? fVNDate(normalizeTimestamp(order.createdAt)) : 'N/A'}
                            </Typography>
                          </TableCell>
                          <TableCell data-label={t('Payment Status')}>
                            <StatusChip type="payment" status={order.paymentStatus} />
                          </TableCell>
                          <TableCell data-label={t('Order Status')}>
                            <StatusChip type="order" status={order.status} />
                          </TableCell>
                          <TableCell data-label={t('Actions')} align="right">
                            {order.paymentStatus === 'completed' ? (
                              <Chip label={t('Paid')} color="success" size="small" />
                            ) : (
                              <Button
                                variant="contained"
                                size="small"
                                startIcon={<Payment />}
                                onClick={() => handlePayNow(order)}
                                disabled={paymentModalOpen}
                              >
                                {t('Pay Now')}
                              </Button>
                            )}
                          </TableCell>
                        </TableRow>
                      ))}
                    </TableBody>
                  </Table>
                </ResponsiveTable>

                {/* Pagination */}
                {pageInfo.totalPages > 1 && (
                  <Box sx={{ display: 'flex', justifyContent: 'center', mt: 3 }}>
                    <Pagination
                      count={pageInfo.totalPages}
                      page={pageInfo.currentPage}
                      onChange={(event, value) => setPage(value)}
                      color="primary"
                      showFirstButton
                      showLastButton
                    />
                  </Box>
                )}
              </>
            )}
          </CardContent>
        </Card>

        {/* Payment Modal */}
        {selectedOrder && (
          <PaymentModal
            open={paymentModalOpen}
            onClose={handleCloseModal}
            order={selectedOrder}
            onSuccess={handlePaymentSuccess}
            onError={handlePaymentError}
            userProfile={profile}
          />
        )}
      </Container>
    </Page>
  );
};

export default BidderMyOrdersPage;
