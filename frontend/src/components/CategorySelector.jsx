import { useState, useEffect } from 'react';
import {
  FormControl,
  InputLabel,
  Select,
  MenuItem,
  FormHelperText,
  Box,
  Typography,
  Skeleton,
  Alert,
} from '@mui/material';
import { categoryApi } from '../services/categoryApi';
import { useTranslation } from '../i18n/useTranslation';

const CategorySelector = ({ parentCategory, childCategory, onChange, error, helperText }) => {
  const { t } = useTranslation();
  const [categories, setCategories] = useState([]);
  const [loading, setLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState(null);
  const [availableChildren, setAvailableChildren] = useState([]);

  useEffect(() => {
    const fetchCategories = async () => {
      try {
        setLoading(true);
        setErrorMessage(null);
        const response = await categoryApi.getCategories();
        const categoriesData = response.data || [];
        setCategories(categoriesData);
      } catch (err) {
        setErrorMessage(err.response?.data?.message || err.message || 'Failed to load categories. Please try again later.');
        setCategories([]);
      } finally {
        setLoading(false);
      }
    };
    fetchCategories();
  }, []);

  useEffect(() => {
    if (parentCategory && categories.length > 0) {
      const parent = categories.find((cat) => cat.id === parentCategory);
      setAvailableChildren(parent?.children || []);
    } else {
      setAvailableChildren([]);
    }
  }, [parentCategory, categories]);

  const handleParentChange = (event) => {
    const newParentId = event.target.value;
    // Update parent category
    onChange({
      target: {
        name: 'parentCategory',
        value: newParentId,
      },
    });
    // Reset child category when parent changes (trigger validation)
    if (childCategory) {
      onChange({
        target: {
          name: 'childCategory',
          value: '',
        },
      });
    }
  };

  const handleChildChange = (event) => {
    onChange({
      target: {
        name: 'childCategory',
        value: event.target.value,
      },
    });
  };

  // Show loading state
  if (loading) {
    return (
      <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
        <Typography
          variant="body2"
          sx={{
            color: "text.secondary",
            mb: 2
          }}>
          {t('Select a category and subcategory for your product.')}
        </Typography>
        <Box sx={{ display: 'flex', gap: 2, flexDirection: { xs: 'column', sm: 'row' } }}>
          <Skeleton variant="rectangular" height={56} sx={{ flex: 1 }} />
          <Skeleton variant="rectangular" height={56} sx={{ flex: 1 }} />
        </Box>
      </Box>
    );
  }

  // Show error state
  if (errorMessage) {
    return (
      <Box>
        <Typography
          variant="body2"
          sx={{
            color: "text.secondary",
            mb: 2
          }}>
          {t('Select a category and subcategory for your product.')}
        </Typography>
        <Alert severity="error" sx={{ mb: 2 }}>
          {t(errorMessage)}
        </Alert>
        <Typography variant="caption" sx={{
          color: "text.secondary"
        }}>
          {t('Please refresh the page or contact support if the problem persists.')}
        </Typography>
      </Box>
    );
  }

  // Show empty state if no categories after loading
  if (!loading && !errorMessage && categories.length === 0) {
    return (
      <Box>
        <Typography
          variant="body2"
          sx={{
            color: "text.secondary",
            mb: 2
          }}>
          {t('Select a category and subcategory for your product.')}
        </Typography>
        <Alert severity="warning" sx={{ mb: 2 }}>
          {t('No categories available. Please contact support or try again later.')}
        </Alert>
      </Box>
    );
  }

  return (
    <Box>
      <Typography
        variant="body2"
        sx={{
          color: "text.secondary",
          mb: 2
        }}>
        {t('Select a category and subcategory for your product.')}
      </Typography>
      <Box sx={{ display: 'flex', gap: 2, flexDirection: { xs: 'column', sm: 'row' } }}>
        <FormControl fullWidth error={!!error && !parentCategory} required>
          <InputLabel id="parent-category-label">{t('Parent Category')}</InputLabel>
          <Select
            labelId="parent-category-label"
            id="parent-category"
            value={parentCategory || ''}
            label={t('Parent Category')}
            onChange={handleParentChange}
            disabled={loading}
          >
            <MenuItem value="">
              <em>{t('Select a category')}</em>
            </MenuItem>
            {categories.map((category) => (
              <MenuItem key={category.id} value={category.id}>
                {category.name}
              </MenuItem>
            ))}
          </Select>
          {error && !parentCategory && <FormHelperText>{error}</FormHelperText>}
        </FormControl>

        <FormControl
          fullWidth
          error={!!error && !childCategory}
          required
          disabled={!parentCategory || availableChildren.length === 0 || loading}
        >
          <InputLabel id="child-category-label">{t('Subcategory')}</InputLabel>
          <Select
            labelId="child-category-label"
            id="child-category"
            value={childCategory || ''}
            label={t('Subcategory')}
            onChange={handleChildChange}
            disabled={!parentCategory || availableChildren.length === 0 || loading}
          >
            <MenuItem value="">
              <em>{t('Select a subcategory')}</em>
            </MenuItem>
            {availableChildren.map((child) => (
              <MenuItem key={child.id} value={child.id}>
                {child.name}
              </MenuItem>
            ))}
          </Select>
          {error && !childCategory && <FormHelperText>{error}</FormHelperText>}
        </FormControl>
      </Box>
      {helperText && !error && (
        <FormHelperText sx={{ mt: 1, ml: 1.5 }}>{helperText}</FormHelperText>
      )}
    </Box>
  );
};

export default CategorySelector;

