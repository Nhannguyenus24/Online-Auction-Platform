import { Box, Card, CardContent, Skeleton } from '@mui/material';
import ProductCard from './ProductCard';

const gridSx = {
  display: 'grid',
  gap: { xs: 2, md: 3 },
  gridTemplateColumns: 'repeat(auto-fill, minmax(min(100%, 240px), 1fr))',
};

/** As many product cards per row as fit, from phone to wide desktop. */
const ProductGrid = ({ products = [], loading = false, skeletonCount = 8, cardProps }) => (
  <Box sx={gridSx} aria-busy={loading}>
    {loading
      ? Array.from({ length: skeletonCount }, (_, index) => (
          <Card variant="outlined" key={index}>
            <Skeleton variant="rectangular" sx={{ aspectRatio: '4 / 3', height: 'auto' }} />
            <CardContent>
              <Skeleton width="90%" />
              <Skeleton width="60%" />
              <Skeleton width="40%" height={32} />
            </CardContent>
          </Card>
        ))
      : products.map((product) => <ProductCard key={product.id} product={product} {...cardProps} />)}
  </Box>
);

export default ProductGrid;
