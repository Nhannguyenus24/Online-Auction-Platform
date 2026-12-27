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
  Skeleton,
  CircularProgress,
} from '@mui/material';
import {
  Category,
  Search,
  Add,
  Edit,
  Delete,
  Visibility,
  Warning,
  CheckCircle,
} from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import { normalizeTimestamp } from '../../utils/formatTime';
import { categoryApi } from '../../services/categoryApi';
import { adminApi } from '../../services/adminApi';
import { useTranslation } from '../../i18n/useTranslation';
import ResponsiveTable from '../../components/ResponsiveTable';

const CategoryManagementPage = () => {
  const { t } = useTranslation();
  const theme = useTheme();
  const { enqueueSnackbar } = useSnackbar();
  
  // State management
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(10);
  const [searchQuery, setSearchQuery] = useState('');
  const [openDialog, setOpenDialog] = useState(false);
  const [dialogMode, setDialogMode] = useState('create'); // 'create', 'edit', 'delete'
  const [selectedCategory, setSelectedCategory] = useState(null);
  const [formData, setFormData] = useState({
    name: '',
    parentId: '',
    description: '',
    status: 'Active',
  });
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [allCategories, setAllCategories] = useState([]);

  // Fetch categories on component mount
  useEffect(() => {
    fetchCategories();
  }, []);

  const fetchCategories = async () => {
    setLoading(true);
    try {
      const response = await categoryApi.getCategories();
      if (response.success) {
        // Flatten the nested structure into a flat list
        const flatCategories = [];
        response.data.forEach(parent => {
          flatCategories.push({
            id: parent.id,
            name: parent.name,
            parentId: null,
            description: '',
            productCount: 0,
            status: 'Active',
            createdAt: normalizeTimestamp(parent.createdAt).toISOString().split('T')[0],
            updatedAt: normalizeTimestamp(parent.createdAt).toISOString().split('T')[0],
          });
          
          if (parent.children && parent.children.length > 0) {
            parent.children.forEach(child => {
              flatCategories.push({
                id: child.id,
                name: child.name,
                parentId: parent.id,
                description: '',
                productCount: 0,
                status: 'Active',
                createdAt: normalizeTimestamp(child.createdAt).toISOString().split('T')[0],
                updatedAt: normalizeTimestamp(child.createdAt).toISOString().split('T')[0],
              });
            });
          }
        });
        setAllCategories(flatCategories);
      }
    } catch (error) {
      console.error('Error fetching categories:', error);
      enqueueSnackbar(error.response?.data?.message || t('Failed to load categories'), { variant: 'error' });
    } finally {
      setLoading(false);
    }
  };

  // Filter logic
  const filteredCategories = useMemo(() => {
    return allCategories.filter(category => {
      const matchesSearch = 
        category.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
        category.description.toLowerCase().includes(searchQuery.toLowerCase()) ||
        category.id.toString().includes(searchQuery);
      
      return matchesSearch;
    });
  }, [allCategories, searchQuery]);

  // Paginated data
  const paginatedCategories = useMemo(() => {
    const startIndex = page * rowsPerPage;
    return filteredCategories.slice(startIndex, startIndex + rowsPerPage);
  }, [filteredCategories, page, rowsPerPage]);

  // Parent categories for dropdown
  const parentCategories = useMemo(() => 
    allCategories.filter(cat => cat.parentId === null),
    [allCategories]
  );

  // Handlers
  const handleChangePage = (event, newPage) => {
    setPage(newPage);
  };

  const handleChangeRowsPerPage = (event) => {
    setRowsPerPage(parseInt(event.target.value, 10));
    setPage(0);
  };

  const handleOpenDialog = (mode, category = null) => {
    setDialogMode(mode);
    setSelectedCategory(category);
    
    if (mode === 'create') {
      setFormData({
        name: '',
        parentId: '',
        description: '',
        status: 'Active',
      });
    } else if (mode === 'edit' && category) {
      setFormData({
        name: category.name,
        parentId: category.parentId || '',
        description: category.description,
        status: category.status,
      });
    }
    
    setOpenDialog(true);
  };

  const handleCloseDialog = () => {
    setOpenDialog(false);
    setSelectedCategory(null);
  };

  const handleSaveCategory = async () => {
    if (!formData.name.trim()) {
      enqueueSnackbar(t('Please enter a category name'), { variant: 'warning' });
      return;
    }

    setSaving(true);
    try {
      if (dialogMode === 'create') {
        const response = await adminApi.createCategory(
          formData.name,
          formData.parentId || 0
        );
        
        if (response.success) {
          enqueueSnackbar(response.message || t('Category created'), { variant: 'success' });
          await fetchCategories();
          handleCloseDialog();
        } else {
          enqueueSnackbar(response.message || t('Failed to create category'), { variant: 'error' });
        }
      } else if (dialogMode === 'edit' && selectedCategory) {
        const response = await adminApi.updateCategory(
          selectedCategory.id,
          formData.name,
          formData.parentId || 0
        );
        
        if (response.success) {
          enqueueSnackbar(response.message || t('Category updated'), { variant: 'success' });
          await fetchCategories();
          handleCloseDialog();
        } else {
          enqueueSnackbar(response.message || t('Failed to update category'), { variant: 'error' });
        }
      }
    } catch (error) {
      console.error('Error saving category:', error);
      enqueueSnackbar(
        error.response?.data?.message || t('Failed to save category'), 
        { variant: 'error' }
      );
    } finally {
      setSaving(false);
    }
  };

  const handleDeleteCategory = async () => {
    if (!selectedCategory) return;

    setSaving(true);
    try {
      const response = await adminApi.deleteCategory(selectedCategory.id);
      
      if (response.success) {
        enqueueSnackbar(response.message || t('Category deleted'), { variant: 'success' });
        await fetchCategories();
        handleCloseDialog();
      } else {
        if (response.hasProducts) {
          enqueueSnackbar(t('Cannot delete a category that has products'), { variant: 'error' });
        } else {
          enqueueSnackbar(response.message || t('Could not delete the category'), { variant: 'error' });
        }
      }
    } catch (error) {
      console.error('Error deleting category:', error);
      enqueueSnackbar(
        error.response?.data?.message || t('Failed to delete category'), 
        { variant: 'error' }
      );
    } finally {
      setSaving(false);
    }
  };

  const getParentCategoryName = (parentId) => {
    if (!parentId) return '—';
    const parent = allCategories.find(cat => cat.id === parentId);
    return parent ? parent.name : '—';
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
            {t('Category Management')}
          </Typography>
          <Typography variant="body1" sx={{
            color: "text.secondary"
          }}>
            {t('Manage product categories and subcategories')}
          </Typography>
        </Box>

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
                bgcolor: alpha(theme.palette.primary.main, 0.1),
                color: theme.palette.primary.main,
              }}
            >
              <Category />
            </Avatar>
            <Typography variant="h5" sx={{
              fontWeight: 700
            }}>
              {t('Categories List')}
            </Typography>
            <Box sx={{ flexGrow: 1 }} />
            <Button
              variant="contained"
              startIcon={<Add />}
              onClick={() => handleOpenDialog('create')}
            >
              {t('Add Category')}
            </Button>
          </Stack>

          {/* Search */}
          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={2} sx={{
            mb: 3
          }}>
            <TextField
              fullWidth
              placeholder={t('Search by name, description, or ID...')}
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              disabled={loading}
              sx={{ maxWidth: { sm: 500 } }}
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
          </Stack>

          {/* Results Summary */}
          <Box sx={{
            mb: 2
          }}>
            <Typography variant="body2" sx={{
              color: "text.secondary"
            }}>
              {t('Showing')} {paginatedCategories.length} {t('of')} {filteredCategories.length} {t('categories')}
              {searchQuery && t(' (filtered)')}
            </Typography>
          </Box>

          {/* Loading State */}
          {loading ? (
            <Box
              sx={{
                display: "flex",
                flexDirection: "column",
                gap: 2,
                py: 2
              }}>
              <Skeleton variant="rectangular" height={56} />
              <Skeleton variant="rectangular" height={400} />
            </Box>
          ) : (
            <>
              {/* Categories Table */}
              <ResponsiveTable>
            <Table>
              <TableHead>
                <TableRow>
                  <TableCell>{t('ID')}</TableCell>
                  <TableCell>{t('Category Name')}</TableCell>
                  <TableCell>{t('Parent Category')}</TableCell>
                  <TableCell>{t('Description')}</TableCell>
                  <TableCell align="center">{t('Products')}</TableCell>
                  <TableCell>{t('Status')}</TableCell>
                  <TableCell>{t('Created Date')}</TableCell>
                  <TableCell align="center">{t('Actions')}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {paginatedCategories.map((category) => (
                  <TableRow
                    key={category.id}
                    sx={{
                      '&:hover': { bgcolor: alpha(theme.palette.primary.main, 0.05) },
                    }}
                  >
                    <TableCell data-label={t('ID')}>
                      <Typography variant="body2" sx={{
                        fontWeight: 600
                      }}>
                        #{category.id}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Category Name')}>
                      <Stack direction="row" spacing={1} sx={{
                        alignItems: "center"
                      }}>
                        <Typography variant="body2" sx={{
                          fontWeight: 600
                        }}>
                          {category.name}
                        </Typography>
                        {category.parentId && (
                          <Chip
                            label={t('Sub')}
                            size="small"
                            variant="outlined"
                            sx={{ height: 20, fontSize: '0.7rem' }}
                          />
                        )}
                      </Stack>
                    </TableCell>
                    
                    <TableCell data-label={t('Parent Category')}>
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>
                        {getParentCategoryName(category.parentId)}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Description')}>
                      <Typography
                        variant="body2"
                        sx={{
                          color: "text.secondary",
                          maxWidth: 300,
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                          whiteSpace: 'nowrap'
                        }}>
                        {category.description}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Products')} align="center">
                      <Chip
                        label={category.productCount}
                        size="small"
                        color={category.productCount > 0 ? 'primary' : 'default'}
                        sx={{ fontWeight: 600 }}
                      />
                    </TableCell>
                    
                    <TableCell data-label={t('Status')}>
                      <Chip
                        label={t(category.status)}
                        size="small"
                        color={category.status === 'Active' ? 'success' : 'default'}
                        icon={category.status === 'Active' ? <CheckCircle fontSize="small" /> : undefined}
                      />
                    </TableCell>
                    
                    <TableCell data-label={t('Created Date')}>
                      <Typography variant="body2" sx={{
                        color: "text.secondary"
                      }}>
                        {category.createdAt}
                      </Typography>
                    </TableCell>
                    
                    <TableCell data-label={t('Actions')} align="center">
                      <Stack direction="row" spacing={0.5} sx={{
                        justifyContent: "center"
                      }}>
                        <Tooltip title={t('View Details')}>
                          <IconButton size="small" color="info">
                            <Visibility fontSize="small" />
                          </IconButton>
                        </Tooltip>
                        <Tooltip title={t('Edit Category')}>
                          <IconButton 
                            size="small" 
                            color="primary"
                            onClick={() => handleOpenDialog('edit', category)}
                          >
                            <Edit fontSize="small" />
                          </IconButton>
                        </Tooltip>
                        <Tooltip 
                          title={category.productCount > 0 
                            ? t('Cannot delete - products exist') 
                            : t('Delete Category')
                          }
                        >
                          <span>
                            <IconButton 
                              size="small" 
                              color="error"
                              aria-label={t('Delete Category')}
                              disabled={category.productCount > 0}
                              onClick={() => handleOpenDialog('delete', category)}
                            >
                              <Delete fontSize="small" />
                            </IconButton>
                          </span>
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
            count={filteredCategories.length}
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

        {/* Create/Edit Dialog */}
        <Dialog 
          open={openDialog && dialogMode !== 'delete'} 
          onClose={handleCloseDialog}
          maxWidth="sm"
          fullWidth
        >
          <DialogTitle>
            {dialogMode === 'create' ? t('Create New Category') : t('Edit Category')}
          </DialogTitle>
          <DialogContent>
            <Stack spacing={3} sx={{ mt: 2 }}>
              <TextField
                label={t('Category Name')}
                fullWidth
                required
                value={formData.name}
                onChange={(e) => setFormData({ ...formData, name: e.target.value })}
              />
              
              <FormControl fullWidth>
                <InputLabel>{t('Parent Category')}</InputLabel>
                <Select
                  value={formData.parentId}
                  label={t('Parent Category')}
                  onChange={(e) => setFormData({ ...formData, parentId: e.target.value })}
                >
                  <MenuItem value="">
                    <em>{t('None (Main Category)')}</em>
                  </MenuItem>
                  {parentCategories.map(cat => (
                    <MenuItem key={cat.id} value={cat.id}>
                      {cat.name}
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>
              
              <TextField
                label={t('Description')}
                fullWidth
                multiline
                rows={3}
                value={formData.description}
                onChange={(e) => setFormData({ ...formData, description: e.target.value })}
              />
              
              <FormControl fullWidth>
                <InputLabel>{t('Status')}</InputLabel>
                <Select
                  value={formData.status}
                  label={t('Status')}
                  onChange={(e) => setFormData({ ...formData, status: e.target.value })}
                >
                  <MenuItem value="Active">{t('Active')}</MenuItem>
                  <MenuItem value="Inactive">{t('Inactive')}</MenuItem>
                </Select>
              </FormControl>
            </Stack>
          </DialogContent>
          <DialogActions>
            <Button onClick={handleCloseDialog} disabled={saving}>
              {t('Cancel')}
            </Button>
            <Button 
              onClick={handleSaveCategory} 
              variant="contained"
              disabled={!formData.name || saving}
            >
              {saving ? t('Saving...') : (dialogMode === 'create' ? t('Create') : t('Save Changes'))}
            </Button>
          </DialogActions>
        </Dialog>

        {/* Delete Confirmation Dialog */}
        <Dialog 
          open={openDialog && dialogMode === 'delete'} 
          onClose={handleCloseDialog}
          maxWidth="xs"
          fullWidth
        >
          <DialogTitle>
            <Stack direction="row" spacing={1} sx={{
              alignItems: "center"
            }}>
              <Warning color="error" />
              <Typography variant="h6">{t('Confirm Delete')}</Typography>
            </Stack>
          </DialogTitle>
          <DialogContent>
            <Typography>
              {t('Are you sure you want to delete the category "')}<strong>{selectedCategory?.name}</strong>"?
            </Typography>
            <Typography
              variant="body2"
              sx={{
                color: "text.secondary",
                mt: 1
              }}>
              {t('This action cannot be undone.')}
            </Typography>
          </DialogContent>
          <DialogActions>
            <Button onClick={handleCloseDialog} disabled={saving}>
              {t('Cancel')}
            </Button>
            <Button 
              onClick={handleDeleteCategory} 
              variant="contained"
              color="error"
              disabled={saving}
            >
              {saving ? t('Deleting...') : t('Delete')}
            </Button>
          </DialogActions>
        </Dialog>
      </Container>
    </Box>
  );
};

export default CategoryManagementPage;
