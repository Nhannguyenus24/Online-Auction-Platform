import { useEffect, useState } from 'react';
import { Box, Typography } from '@mui/material';
import ProductGrid from '../ProductGrid';
import { useTranslation } from '../../i18n/useTranslation';
import { productApi } from '../../services/productApi';

/** Extra suggestions only, so a failure simply hides the section. */
const RelatedProducts = ({ product, isAuthenticated }) => {
  const { t } = useTranslation();
  const [products, setProducts] = useState([]);
  const { id } = product;
  const categoryId = product.category?.id;

  useEffect(() => {
    let cancelled = false;
    // The related endpoint needs a session; visitors get products from the same category.
    const request = isAuthenticated
      ? productApi.getRelatedProducts(id)
      : categoryId
        ? productApi.getProductsByCategory(categoryId, 1, 6)
        : Promise.resolve({ products: [] });
    request
      .then((response) => {
        if (!cancelled) {
          setProducts((response.products || []).filter((item) => item.id !== id).slice(0, 5));
        }
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [id, categoryId, isAuthenticated]);

  if (products.length === 0) return null;

  return (
    <Box component="section">
      <Typography
        variant="h5"
        component="h2"
        sx={{
          fontWeight: "bold",
          mb: 2
        }}>
        {t('Related Products')}
      </Typography>
      <ProductGrid products={products} />
    </Box>
  );
};

export default RelatedProducts;
