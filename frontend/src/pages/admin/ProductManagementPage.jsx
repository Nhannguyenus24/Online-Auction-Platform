import { useState, useMemo, useEffect } from 'react';
import {
  Box,
  Container,
  Typography,
  Paper,
  TextField,
  useTheme,
  alpha,
  Stack,
  Chip,
  Avatar,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableRow,
  TablePagination,
  IconButton,
  Tooltip,
  InputAdornment,
  Button,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogActions,
  FormControl,
  InputLabel,
  Select,
  MenuItem,
  Grid,
  Card,
  CardMedia,
  CardContent,
  Divider,
  Badge,
  CircularProgress,
} from '@mui/material';
import {
  Inventory,
  Search,
  FilterList,
  Visibility,
  Delete,
  CheckCircle,
  Cancel,
  Gavel,
  AttachMoney,
  Person,
  Schedule,
  Warning,
  EmojiEvents,
  RemoveCircleOutlineOutlined,
} from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import { normalizeTimestamp } from '../../utils/formatTime';
import { categoryApi } from '../../services/categoryApi';
import { adminApi } from '../../services/adminApi';
import axiosInstance from '../../utils/axios';
import { useTranslation } from '../../i18n/useTranslation';
import ResponsiveTable from '../../components/ResponsiveTable';

const ProductManagementPage = () => {
  const { t } = useTranslation();
  const theme = useTheme();
  const { enqueueSnackbar } = useSnackbar();
  
  // State management
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(10);
  const [searchQuery, setSearchQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState('All');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [openViewDialog, setOpenViewDialog] = useState(false);
  const [openDeleteDialog, setOpenDeleteDialog] = useState(false);
  const [selectedProduct, setSelectedProduct] = useState(null);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [allProducts, setAllProducts] = useState([]);
  const [categories, setCategories] = useState([]);
  const [removeReason, setRemoveReason] = useState('');

  // Fetch categories and products on component mount
  useEffect(() => {
    initializeData();
  }, []);

  // Reset page to 0 when any filter changes
  useEffect(() => {
    setPage(0);
  }, [searchQuery, statusFilter, categoryFilter]);

  const initializeData = async () => {
    setLoading(true);
    try {
      // First fetch categories
      const categoryResponse = await categoryApi.getCategories();
      if (categoryResponse.success) {
        const cats = [];
        categoryResponse.data.forEach(parent => {
          cats.push({ id: parent.id, name: parent.name });
          if (parent.children) {
            parent.children.forEach(child => {
              cats.push({ id: child.id, name: child.name });
            });
          }
        });
        setCategories(cats);

        // Set first category as default and fetch its products
        if (cats.length > 0) {
          setCategoryFilter(cats[0].name);
          await fetchProductsByCategory(cats[0].name);
        }
      }
    } catch (error) {
      console.error('Error initializing data:', error);
      enqueueSnackbar(t('Failed to load data'), { variant: 'error' });
    } finally {
      setLoading(false);
    }
  };

  const fetchAllProducts = async (categoriesToFetch = categories) => {
    try {
      const allProductsData = [];
      
      // Fetch products from all categories in parallel
      const fetchPromises = categoriesToFetch.map(cat => 
        axiosInstance.get('/api/guest/products/by-category', {
          params: {
            categoryId: cat.id,
            status: 'all',
            page: 1,
            limit: 100,
          }
        }).then(response => {
          if (response.data.success && response.data.products) {
            return response.data.products;
          }
          return [];
        }).catch(error => {
          console.error(`Error fetching products for category ${cat.id}:`, error);
          return [];
        })
      );

      const results = await Promise.all(fetchPromises);
      results.forEach(products => {
        allProductsData.push(...products);
      });

      // Remove duplicates by product id
      const uniqueProducts = allProductsData.reduce((acc, product) => {
        if (!acc.find(p => p.id === product.id)) {
          acc.push(product);
        }
        return acc;
      }, []);

      // Transform products to match the expected format
      const transformedProducts = uniqueProducts.map(product => ({
        id: product.id,
        name: product.title,
        image: product.images && product.images.length > 0 ? product.images[0].url : '',
        category: product.categoryName || 'Unknown',
        categoryId: product.categoryId,
        startPrice: product.startingPrice || 0,
        currentPrice: product.currentPrice || 0,
        buyNowPrice: product.buyNowPrice || 0,
        bidCount: product.bidsCount || 0,
        status: product.status === 'active' ? 'Active' : 
                product.status === 'ended' ? 'Completed' : 
                product.status === 'cancelled' ? 'Cancelled' : 'Pending',
        seller: {
          id: product.sellerId,
          name: product.sellerName || 'Unknown',
          rating: product.sellerRatingPercent ? (product.sellerRatingPercent / 20).toFixed(1) : '0.0',
        },
        startDate: product.startsAt ? normalizeTimestamp(product.startsAt).toLocaleDateString() : '',
        endDate: product.endsAt ? normalizeTimestamp(product.endsAt).toLocaleDateString() : '',
        description: product.description || '',
        views: product.viewsCount || 0,
        isFlagged: false,
        winner: product.status === 'ended' && product.highestBidderMasked ? {
          name: product.highestBidderMasked,
          finalPrice: product.currentPrice,
        } : null,
      }));

      setAllProducts(transformedProducts);
    } catch (error) {
      console.error('Error fetching products:', error);
      enqueueSnackbar(t('Failed to load the product list'), { variant: 'error' });
    }
  };

  const fetchProductsByCategory = async (categoryName) => {
    setLoading(true);
    try {
      // Find category by name
      const category = categories.find(cat => cat.name === categoryName);
      if (!category) {
        enqueueSnackbar(t('Category not found'), { variant: 'error' });
        return;
      }

      const response = await axiosInstance.get('/api/guest/products/by-category', {
        params: {
          categoryId: category.id,
          status: '',
          page: 1,
          limit: 20,
        }
      });

      if (response.data.success && response.data.products) {
        // Transform products
        const transformedProducts = response.data.products.map(product => ({
          id: product.id,
          name: product.title,
          image: product.images && product.images.length > 0 ? product.images[0].url : '',
          category: product.categoryName || 'Unknown',
          categoryId: product.categoryId,
          startPrice: product.startingPrice || 0,
          currentPrice: product.currentPrice || 0,
          buyNowPrice: product.buyNowPrice || 0,
          bidCount: product.bidsCount || 0,
          status: product.status === 'active' ? 'Active' : 
                  product.status === 'ended' ? 'Completed' : 
                  product.status === 'cancelled' ? 'Cancelled' : 'Pending',
          seller: {
            id: product.sellerId,
            name: product.sellerName || 'Unknown',
            rating: product.sellerRatingPercent ? (product.sellerRatingPercent / 20).toFixed(1) : '0.0',
          },
          startDate: product.startsAt ? normalizeTimestamp(product.startsAt).toLocaleDateString() : '',
          endDate: product.endsAt ? normalizeTimestamp(product.endsAt).toLocaleDateString() : '',
          description: product.description || '',
          views: product.viewsCount || 0,
          isFlagged: false,
          winner: product.status === 'ended' && product.highestBidderMasked ? {
            name: product.highestBidderMasked,
            finalPrice: product.currentPrice,
          } : null,
        }));

        setAllProducts(transformedProducts);
      }
    } catch (error) {
      console.error('Error fetching products by category:', error);
      enqueueSnackbar(t('Failed to load products in this category'), { variant: 'error' });
    } finally {
      setLoading(false);
    }
  };

  // Filter logic
  const filteredProducts = useMemo(() => {
    return allProducts.filter(product => {
      const matchesSearch = 
        product.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
        product.seller.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
        product.id.toString().includes(searchQuery);
      
      const matchesStatus = statusFilter === 'All' || product.status === statusFilter;
      const matchesCategory = categoryFilter === 'All' || product.category === categoryFilter;
      
      return matchesSearch && matchesStatus && matchesCategory;
    });
  }, [allProducts, searchQuery, statusFilter, categoryFilter]);

  // Paginated data
  const paginatedProducts = useMemo(() => {
    const startIndex = page * rowsPerPage;
    return filteredProducts.slice(startIndex, startIndex + rowsPerPage);
  }, [filteredProducts, page, rowsPerPage]);

  // Statistics
  const stats = useMemo(() => {
    return {
      total: allProducts.length,
      active: allProducts.filter(p => p.status === 'Active').length,
      completed: allProducts.filter(p => p.status === 'Completed').length,
      cancelled: allProducts.filter(p => p.status === 'Cancelled').length,
    };
  }, [allProducts]);

  // Handlers
  const handleChangePage = (event, newPage) => {
    setPage(newPage);
  };

  const handleChangeRowsPerPage = (event) => {
    setRowsPerPage(parseInt(event.target.value, 10));
    setPage(0);
  };

  const handleViewProduct = (product) => {
    setSelectedProduct(product);
    setOpenViewDialog(true);
  };

  const handleDeleteProduct = (product) => {
    setSelectedProduct(product);
    setOpenDeleteDialog(true);
  };

  const handleCategoryFilterChange = async (newCategory) => {
    setCategoryFilter(newCategory);
    setPage(0); // Reset to first page
    
    // Fetch products for specific category
    await fetchProductsByCategory(newCategory);
  };

  const handleConfirmDelete = async () => {
    if (!selectedProduct || !removeReason.trim()) {
      enqueueSnackbar(t('Please enter a reason for removing the product'), { variant: 'warning' });
      return;
    }

    setSaving(true);
    try {
      const response = await adminApi.removeProduct(selectedProduct.id, removeReason);
      
      if (response.success) {
        enqueueSnackbar(response.message || t('Product removed'), { variant: 'success' });
        await fetchAllProducts();
        setOpenDeleteDialog(false);
        setSelectedProduct(null);
        setRemoveReason('');
      } else {
        enqueueSnackbar(response.message || t('Could not remove the product'), { variant: 'error' });
      }
    } catch (error) {
      console.error('Error removing product:', error);
      enqueueSnackbar(
        error.response?.data?.message || t('Failed to remove product'), 
        { variant: 'error' }
      );
    } finally {
      setSaving(false);
    }
  };

  const getStatusColor = (status) => {
    switch (status) {
      case 'Active': return 'success';
      case 'Completed': return 'info';
      case 'Cancelled': return 'error';
      case 'Pending': return 'warning';
      default: return 'default';
    }
  };

  return (
    <Box
      sx={{
        minHeight: '100vh',
        bgcolor: 'background.default',
        pt: 3,
        pb: 6,
      }}
    >
      <Container maxWidth="xl">
        {/* Header */}
        <Box sx={{
          mb: 4
        }}>
          <Typography variant="h3" gutterBottom sx={{
            fontWeight: 700
          }}>
            {t('Product Management')}
          </Typography>
          <Typography variant="body1" sx={{
            color: "text.secondary"
          }}>
            {t('Monitor and manage all auction products')}
          </Typography>
        </Box>

        {/* Statistics Cards */}
        <Grid container spacing={3} sx={{
          mb: 4
        }}>
          <Grid size={{ xs: 12, sm: 6, md: 3 }}>
            <Card sx={{ bgcolor: alpha(theme.palette.primary.main, 0.05) }}>
              <CardContent>
                <Stack
                  direction="row"
                  sx={{
                    justifyContent: "space-between",
                    alignItems: "center"
                  }}>
                  <Box>
                    <Typography variant="body2" gutterBottom sx={{
                      color: "text.secondary"
                    }}>
                      {t('Total Products')}
                    </Typography>
                    <Typography variant="h4" sx={{
                      fontWeight: 700
                    }}>
                      {stats.total}
                    </Typography>
                  </Box>
                  <Avatar sx={{ bgcolor: theme.palette.primary.main, width: 56, height: 56 }}>
                    <Inventory fontSize="large" />
                  </Avatar>
                </Stack>
              </CardContent>
            </Card>
          </Grid>
          <Grid size={{ xs: 12, sm: 6, md: 3 }}>
            <Card sx={{ bgcolor: alpha(theme.palette.success.main, 0.05) }}>
              <CardContent>
                <Stack
                  direction="row"
                  sx={{
                    justifyContent: "space-between",
                    alignItems: "center"
                  }}>
                  <Box>
                    <Typography variant="body2" gutterBottom sx={{
                      color: "text.secondary"
                    }}>
                      {t('Active Auctions')}
                    </Typography>
                    <Typography
                      variant="h4"
                      sx={{
                        fontWeight: 700,
                        color: "success.main"
                      }}>
                      {stats.active}
                    </Typography>
                  </Box>
                  <Avatar sx={{ bgcolor: theme.palette.success.main, width: 56, height: 56 }}>
                    <Gavel fontSize="large" />
                  </Avatar>
                </Stack>
              </CardContent>
            </Card>
          </Grid>
          <Grid size={{ xs: 12, sm: 6, md: 3 }}>
            <Card sx={{ bgcolor: alpha(theme.palette.info.main, 0.05) }}>
              <CardContent>
                <Stack
                  direction="row"
                  sx={{
                    justifyContent: "space-between",
                    alignItems: "center"
                  }}>
                  <Box>
                    <Typography variant="body2" gutterBottom sx={{
                      color: "text.secondary"
                    }}>
                      {t('Completed')}
                    </Typography>
                    <Typography
                      variant="h4"
                      sx={{
                        fontWeight: 700,
                        color: "info.main"
                      }}>
                      {stats.completed}
                    </Typography>
                  </Box>
                  <Avatar sx={{ bgcolor: theme.palette.info.main, width: 56, height: 56 }}>
                    <EmojiEvents fontSize="large" />
                  </Avatar>
                </Stack>
              </CardContent>
            </Card>
          </Grid>
          <Grid size={{ xs: 12, sm: 6, md: 3 }}>
            <Card sx={{ bgcolor: alpha(theme.palette.error.main, 0.05) }}>
              <CardContent>
                <Stack
                  direction="row"
                  sx={{
                    justifyContent: "space-between",
                    alignItems: "center"
                  }}>
                  <Box>
                    <Typography variant="body2" gutterBottom sx={{
                      color: "text.secondary"
                    }}>
                      {t('Cancelled')}
                    </Typography>
                    <Typography
                      variant="h4"
                      sx={{
                        fontWeight: 700,
                        color: "error.main"
                      }}>
                      {stats.cancelled}
                    </Typography>
                  </Box>
                  <Avatar sx={{ bgcolor: theme.palette.error.main, width: 56, height: 56 }}>
                    <Cancel fontSize="large" />
                  </Avatar>
                </Stack>
              </CardContent>
            </Card>
          </Grid>
        </Grid>

        {/* Main Content */}
        <Paper sx={{ p: 4 }}>
          <Stack
            direction="row"
            spacing={2}
            sx={{
              alignItems: "center",
              mb: 3
            }}>
            <Avatar
              sx={{
                bgcolor: alpha(theme.palette.info.main, 0.1),
                color: theme.palette.info.main,
              }}
            >
              <FilterList />
            </Avatar>
            <Typography variant="h5" sx={{
              fontWeight: 700
            }}>
              {t('Products List')}
            </Typography>
          </Stack>

          {/* Filters and Search */}
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{
            mb: 3
          }}>
            <TextField
              fullWidth
              placeholder={t('Search by product name, seller, or ID...')}
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              sx={{ maxWidth: { sm: 400 } }}
              slotProps={{
                input: {
                  startAdornment: (
                    <InputAdornment position="start">
                      <Search />
                    </InputAdornment>
                  ),
                }
              }}
            />
            
            <FormControl sx={{ minWidth: 150 }}>
              <InputLabel>{t('Status')}</InputLabel>
              <Select
                value={statusFilter}
                label={t('Status')}
                onChange={(e) => setStatusFilter(e.target.value)}
              >
                <MenuItem value="All">{t('All Status')}</MenuItem>
                <MenuItem value="Active">{t('Active')}</MenuItem>
                <MenuItem value="Completed">{t('Completed')}</MenuItem>
                <MenuItem value="Cancelled">{t('Cancelled')}</MenuItem>
                <MenuItem value="Pending">{t('Pending')}</MenuItem>
              </Select>
            </FormControl>

            <FormControl sx={{ minWidth: 150 }}>
              <InputLabel>{t('Category')}</InputLabel>
              <Select
                value={categoryFilter}
                label={t('Category')}
                onChange={(e) => handleCategoryFilterChange(e.target.value)}
                disabled={loading}
              >
                {categories.map(cat => (
                  <MenuItem key={cat.id} value={cat.name}>{cat.name}</MenuItem>
                ))}
              </Select>
            </FormControl>

            <Button
              variant="outlined"
              startIcon={<FilterList />}
              onClick={() => {
                setStatusFilter('All');
                if (categories.length > 0) {
                  handleCategoryFilterChange(categories[0].name);
                }
                setSearchQuery('');
              }}
            >
              {t('Clear')}
            </Button>
          </Stack>

          {/* Results Summary */}
          <Box sx={{
            mb: 2
          }}>
            <Typography variant="body2" sx={{
              color: "text.secondary"
            }}>
              {t('Showing')} {paginatedProducts.length} {t('of')} {filteredProducts.length} {t('products')}
              {(statusFilter !== 'All' || categoryFilter !== 'All' || searchQuery) && t(' (filtered)')}
            </Typography>
          </Box>

          {/* Loading State */}
          {loading ? (
            <Box
              sx={{
                display: "flex",
                justifyContent: "center",
                alignItems: "center",
                py: 8
              }}>
              <CircularProgress />
            </Box>
          ) : (
            <>
          {/* Products Table */}
          <ResponsiveTable>
            <Table>
              <TableHead>
                <TableRow>
                  <TableCell>{t('ID')}</TableCell>
                  <TableCell>{t('Product')}</TableCell>
                  <TableCell>{t('Category')}</TableCell>
                  <TableCell>{t('Seller')}</TableCell>
                  <TableCell align="right">{t('Start Price')}</TableCell>
                  <TableCell align="right">{t('Current Price')}</TableCell>
                  <TableCell align="center">{t('Bids')}</TableCell>
                  <TableCell>{t('Status')}</TableCell>
                  <TableCell>{t('End Date')}</TableCell>
                  <TableCell align="center">{t('Actions')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {paginatedProducts.map((product) => (
                  <TableRow
                    key={product.id}
                    sx={{
                      '&:hover': { bgcolor: alpha(theme.palette.primary.main, 0.05) },
                    }}
                  >
                    <TableCell data-label={t('ID')}>
                      <Typography variant="body2" sx={{
                        fontWeight: 600
                      }}>
                        #{product.id}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Product')}>
                      <Stack direction="row" spacing={2} sx={{
                        alignItems: "center"
                      }}>
                        <Avatar
                          variant="rounded"
                          src={product.image}
                          alt={product.name}
                          sx={{ width: 56, height: 56 }}
                        />
                        <Box>
                          <Typography variant="body2" sx={{
                            fontWeight: 600
                          }}>
                            {product.name}
                          </Typography>
                          {product.isFlagged && (
                            <Chip
                              icon={<Warning fontSize="small" />}
                              label={t('Flagged')}
                              size="small"
                              color="error"
                              variant="outlined"
                              sx={{ mt: 0.5, height: 20, fontSize: '0.7rem' }}
                            />
                          )}
                        </Box>
                      </Stack>
                    </TableCell>
                    
                    <TableCell data-label={t('Category')}>
                      <Chip
                        label={product.category}
                        size="small"
                        variant="outlined"
                      />
                    </TableCell>
                    
                    <TableCell data-label={t('Seller')}>
                      <Typography variant="body2" sx={{
                        fontWeight: 500
                      }}>
                        {product.seller.name}
                      </Typography>
                      <Typography variant="caption" sx={{
                        color: "text.secondary"
                      }}>
                        ⭐ {product.seller.rating}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Start Price')} align="right">
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>
                        ${product.startPrice.toFixed(2)}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Current Price')} align="right">
                      <Typography
                        variant="body2"
                        sx={{
                          fontWeight: 600,
                          color: "success.main"
                        }}>
                        ${product.currentPrice.toFixed(2)}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Bids')} align="center">
                      <Badge badgeContent={product.bidCount} color="primary">
                        <Gavel color="action" />
                      </Badge>
                    </TableCell>
                    
                    <TableCell data-label={t('Status')}>
                      <Chip
                        label={t(product.status)}
                        size="small"
                        color={getStatusColor(product.status)}
                        icon={
                          product.status === 'Active' ? <CheckCircle fontSize="small" /> :
                          product.status === 'Completed' ? <EmojiEvents fontSize="small" /> :
                          product.status === 'Cancelled' ? <Cancel fontSize="small" /> : undefined
                        }
                      />
                    </TableCell>
                    
                    <TableCell data-label={t('End Date')}>
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>
                        {product.endDate}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Actions')} align="center">
                      <Stack direction="row" spacing={0.5} sx={{
                        justifyContent: "center"
                      }}>
                        <Tooltip title={t('View Details')}>
                          <IconButton 
                            size="small" 
                            color="info"
                            onClick={() => handleViewProduct(product)}
                          >
                            <Visibility fontSize="small" />
                          </IconButton>
                        </Tooltip>
                        <Tooltip title={t('Remove Product')}>
                          <IconButton 
                            size="small" 
                            color="error"
                            onClick={() => handleDeleteProduct(product)}
                          >
                            <RemoveCircleOutlineOutlined fontSize="small" />
                          </IconButton>
                        </Tooltip>
                      </Stack>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </ResponsiveTable>

          {/* Pagination */}
          <TablePagination
            labelRowsPerPage={t('Rows per page')}
            component="div"
            count={filteredProducts.length}
            page={page}
            onPageChange={handleChangePage}
            rowsPerPage={rowsPerPage}
            onRowsPerPageChange={handleChangeRowsPerPage}
            rowsPerPageOptions={[5, 10, 25, 50]}
            sx={{ borderTop: `1px solid ${theme.palette.divider}`, mt: 2 }}
          />
            </>
          )}
        </Paper>

        {/* View Product Dialog */}
        <Dialog 
          open={openViewDialog} 
          onClose={() => setOpenViewDialog(false)}
          maxWidth="md"
          fullWidth
        >
          <DialogTitle>
            {t('Product Details')}
          </DialogTitle>
          <DialogContent>
            {selectedProduct && (
              <Grid container spacing={3} sx={{ mt: 0.5 }}>
                <Grid size={{ xs: 12, md: 5 }}>
                  <CardMedia
                    component="img"
                    image={selectedProduct.image}
                    alt={selectedProduct.name}
                    sx={{ borderRadius: 2, width: '100%' }}
                  />
                </Grid>
                <Grid size={{ xs: 12, md: 7 }}>
                  <Stack spacing={2}>
                    <Box>
                      <Typography variant="h5" gutterBottom sx={{
                        fontWeight: 700
                      }}>
                        {selectedProduct.name}
                      </Typography>
                      <Chip
                        label={t(selectedProduct.status)}
                        size="small"
                        color={getStatusColor(selectedProduct.status)}
                      />
                    </Box>
                    
                    <Divider />
                    
                    <Box>
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>{t('Category')}</Typography>
                      <Typography variant="body1" sx={{
                        fontWeight: 600
                      }}>{selectedProduct.category}</Typography>
                    </Box>
                    
                    <Grid container spacing={2}>
                      <Grid size={6}>
                        <Typography variant="body2" sx={{
                          color: "text.secondary"
                        }}>{t('Start Price')}</Typography>
                        <Typography variant="h6" sx={{
                          color: "text.primary"
                        }}>
                          ${selectedProduct.startPrice.toFixed(2)}
                        </Typography>
                      </Grid>
                      <Grid size={6}>
                        <Typography variant="body2" sx={{
                          color: "text.secondary"
                        }}>{t('Current Price')}</Typography>
                        <Typography variant="h6" sx={{
                          color: "success.main"
                        }}>
                          ${selectedProduct.currentPrice.toFixed(2)}
                        </Typography>
                      </Grid>
                    </Grid>
                    
                    {selectedProduct.buyNowPrice && selectedProduct.buyNowPrice > 0 && (
                      <Box>
                        <Typography variant="body2" sx={{
                          color: "text.secondary"
                        }}>{t('Buy Now Price')}</Typography>
                        <Typography variant="h6" sx={{
                          color: "primary.main"
                        }}>
                          ${selectedProduct.buyNowPrice.toFixed(2)}
                        </Typography>
                      </Box>
                    )}
                    
                    <Box>
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>{t('Seller')}</Typography>
                      <Stack direction="row" spacing={1} sx={{
                        alignItems: "center"
                      }}>
                        <Person fontSize="small" />
                        <Typography variant="body1" sx={{
                          fontWeight: 600
                        }}>
                          {selectedProduct.seller.name}
                        </Typography>
                        <Typography variant="caption" sx={{
                          color: "text.secondary"
                        }}>
                          (⭐ {selectedProduct.seller.rating})
                        </Typography>
                      </Stack>
                    </Box>
                    
                    <Grid container spacing={2}>
                      <Grid size={6}>
                        <Typography variant="body2" sx={{
                          color: "text.secondary"
                        }}>{t('Total Bids')}</Typography>
                        <Typography variant="h6">{selectedProduct.bidCount}</Typography>
                      </Grid>
                      <Grid size={6}>
                        <Typography variant="body2" sx={{
                          color: "text.secondary"
                        }}>{t('Views')}</Typography>
                        <Typography variant="h6">{selectedProduct.views}</Typography>
                      </Grid>
                    </Grid>
                    
                    <Box>
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>{t('Auction Period')}</Typography>
                      <Stack direction="row" spacing={1} sx={{
                        alignItems: "center"
                      }}>
                        <Schedule fontSize="small" />
                        <Typography variant="body2">
                          {selectedProduct.startDate} - {selectedProduct.endDate}
                        </Typography>
                      </Stack>
                    </Box>
                    
                    {selectedProduct.winner && (
                      <Box sx={{ p: 2, bgcolor: alpha(theme.palette.success.main, 0.1), borderRadius: 2 }}>
                        <Stack
                          direction="row"
                          spacing={1}
                          sx={{
                            alignItems: "center",
                            mb: 1
                          }}>
                          <EmojiEvents color="success" />
                          <Typography
                            variant="subtitle1"
                            sx={{
                              fontWeight: 700,
                              color: "success.main"
                            }}>
                            {t('Auction Winner')}
                          </Typography>
                        </Stack>
                        <Typography variant="body2">
                          <strong>{t('Winner:')}</strong> {selectedProduct.winner.name}
                        </Typography>
                        <Typography variant="body2">
                          <strong>{t('Final Price:')}</strong> ${selectedProduct.winner.finalPrice.toFixed(2)}
                        </Typography>
                        <Typography variant="body2" sx={{
                          color: "text.secondary"
                        }}>
                          {t('Email:')} {selectedProduct.winner.email}
                        </Typography>
                      </Box>
                    )}
                    
                    <Box>
                      <Typography variant="body2" gutterBottom sx={{
                        color: "text.secondary"
                      }}>
                        {t('Description')}
                      </Typography>
                      <Typography variant="body2">
                        {selectedProduct.description}
                      </Typography>
                    </Box>
                  </Stack>
                </Grid>
              </Grid>
            )}
          </DialogContent>
          <DialogActions>
            <Button onClick={() => setOpenViewDialog(false)}>{t('Close')}</Button>
          </DialogActions>
        </Dialog>

        {/* Delete Confirmation Dialog */}
        <Dialog 
          open={openDeleteDialog} 
          onClose={() => setOpenDeleteDialog(false)}
          maxWidth="xs"
          fullWidth
        >
          <DialogTitle>
            <Stack direction="row" spacing={1} sx={{
              alignItems: "center"
            }}>
              <Warning color="error" />
              <Typography variant="h6">{t('Confirm Remove Product')}</Typography>
            </Stack>
          </DialogTitle>
          <DialogContent>
            <Typography>
              {t('Are you sure you want to remove "')}<strong>{selectedProduct?.name}</strong>{t('" from the platform?')}
            </Typography>
            <Typography
              variant="body2"
              sx={{
                color: "text.secondary",
                mt: 1
              }}>
              {t('This action will take down the product listing. This cannot be undone.')}
            </Typography>
            <TextField
              fullWidth
              label={t('Reason for removal')}
              multiline
              rows={3}
              value={removeReason}
              onChange={(e) => setRemoveReason(e.target.value)}
              required
              sx={{ mt: 2 }}
              placeholder={t('Please provide a reason for removing this product...')}
            />
          </DialogContent>
          <DialogActions>
            <Button onClick={() => {
              setOpenDeleteDialog(false);
              setRemoveReason('');
            }} disabled={saving}>
              {t('Cancel')}
            </Button>
            <Button 
              onClick={handleConfirmDelete} 
              variant="contained"
              color="error"
              disabled={!removeReason.trim() || saving}
              startIcon={saving ? <CircularProgress size={20} /> : null}
            >
              {saving ? t('Removing...') : t('Remove Product')}
            </Button>
          </DialogActions>
        </Dialog>
      </Container>
    </Box>
  );
};

export default ProductManagementPage;
