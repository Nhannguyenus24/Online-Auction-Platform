import { useEffect, useState } from 'react';
import { Link as RouterLink, useParams, useSearchParams } from 'react-router-dom';
import {
  Box,
  Breadcrumbs,
  Button,
  Chip,
  Container,
  FormControl,
  InputLabel,
  Link,
  MenuItem,
  Pagination,
  Select,
  Skeleton,
  Stack,
  Typography,
} from '@mui/material';
import { Category, NavigateNext } from '@mui/icons-material';
import EmptyState from '../components/EmptyState';
import ErrorState from '../components/ErrorState';
import Page from '../components/Page';
import ProductGrid from '../components/ProductGrid';
import { useTranslation } from '../i18n/useTranslation';
import { categoryApi } from '../services/categoryApi';
import { productApi } from '../services/productApi';

const ITEMS_PER_PAGE = 12;
const DEFAULT_SORT = 'ending-soon';

const SORT_OPTIONS = [
  ['ending-soon', 'Ending Soon'],
  ['newly-listed', 'Newest First'],
  ['price-low', 'Price: Low to High'],
  ['price-high', 'Price: High to Low'],
  ['most-bids', 'Most Bids'],
];

const CategoryPage = () => {
  const { t } = useTranslation();
  const { parentCategory, childCategory } = useParams();
  const [searchParams, setSearchParams] = useSearchParams();
  const [categories, setCategories] = useState({ loaded: false, items: [], error: '' });
  const [result, setResult] = useState({ key: null, products: [], total: 0, error: '' });
  const [attempt, setAttempt] = useState(0);

  const sort = searchParams.get('sort') || DEFAULT_SORT;
  const page = Math.max(1, parseInt(searchParams.get('page') || '1', 10) || 1);
  const categoryId = childCategory || parentCategory;

  const requestKey = `${categoryId}|${sort}|${page}|${attempt}`;
  const loading = result.key !== requestKey;
  const totalPages = Math.ceil(result.total / ITEMS_PER_PAGE);

  const parent = categories.items.find((item) => String(item.id) === String(parentCategory));
  const child = parent?.children?.find((item) => String(item.id) === String(childCategory));
  const name = child?.name || parent?.name || t('Categories');

  useEffect(() => {
    let cancelled = false;
    categoryApi
      .getCategories()
      .then((response) => {
        if (!cancelled) setCategories({ loaded: true, items: response.data || [], error: '' });
      })
      .catch(() => {
        if (!cancelled) {
          setCategories({
            loaded: true,
            items: [],
            error: 'Failed to load categories. Please try again later.',
          });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [attempt]);

  useEffect(() => {
    if (!categoryId) return undefined;
    let cancelled = false;
    productApi
      .getProductsByCategory(categoryId, page, ITEMS_PER_PAGE, sort)
      .then((response) => {
        if (cancelled) return;
        setResult({
          key: requestKey,
          products: response.products || [],
          total: response.total || 0,
          error: '',
        });
      })
      .catch(() => {
        if (cancelled) return;
        setResult({
          key: requestKey,
          products: [],
          total: 0,
          error: 'Failed to load products. Please try again later.',
        });
      });
    return () => {
      cancelled = true;
    };
  }, [requestKey, categoryId, page, sort]);

  const updateParams = (next) => {
    const params = { sort, page: '1', ...next };
    setSearchParams(
      Object.fromEntries(
        Object.entries(params).filter(
          ([key, value]) => !(key === 'sort' && value === DEFAULT_SORT) && !(key === 'page' && value === '1')
        )
      )
    );
  };

  const retry = () => setAttempt((n) => n + 1);

  // /category lists top-level categories; inside one, its subcategories.
  const chips = parentCategory
    ? parent && [
        { id: 'all', label: t('All'), to: `/category/${parentCategory}`, selected: !childCategory },
        ...(parent.children || []).map((item) => ({
          id: item.id,
          label: item.name,
          to: `/category/${parentCategory}/${item.id}`,
          selected: String(item.id) === String(childCategory),
        })),
      ]
    : categories.items.map((item) => ({ id: item.id, label: item.name, to: `/category/${item.id}` }));

  return (
    <Page title={name}>
      <Box sx={{ bgcolor: 'grey.50', minHeight: '100vh', py: { xs: 2, md: 4 } }}>
        <Container maxWidth="xl">
          <Breadcrumbs separator={<NavigateNext fontSize="small" />} sx={{ mb: 2 }}>
            <Link component={RouterLink} to="/" color="inherit" underline="hover">
              {t('Home')}
            </Link>
            {child && (
              <Link component={RouterLink} to={`/category/${parentCategory}`} color="inherit" underline="hover">
                {parent.name}
              </Link>
            )}
            <Typography sx={{
              color: "text.primary"
            }}>{name}</Typography>
          </Breadcrumbs>

          <Stack
            direction={{ xs: 'column', sm: 'row' }}
            spacing={2}
            sx={{
              justifyContent: "space-between",
              alignItems: { sm: 'center' },
              mb: 2
            }}>
            <Box>
              <Typography variant="h4" component="h1" sx={{
                fontWeight: "bold"
              }}>
                {categories.loaded ? name : <Skeleton width={220} />}
              </Typography>
              {categoryId && !loading && !result.error && (
                <Typography role="status" sx={{
                  color: "text.secondary"
                }}>
                  {t('{n} products found', { n: result.total })}
                </Typography>
              )}
            </Box>
            {categoryId && (
              <FormControl size="small" sx={{ minWidth: 200 }}>
                <InputLabel id="category-sort">{t('Sort By')}</InputLabel>
                <Select
                  labelId="category-sort"
                  label={t('Sort By')}
                  value={sort}
                  onChange={(event) => updateParams({ sort: event.target.value })}
                >
                  {SORT_OPTIONS.map(([value, label]) => (
                    <MenuItem key={value} value={value}>
                      {t(label)}
                    </MenuItem>
                  ))}
                </Select>
              </FormControl>
            )}
          </Stack>

          {categories.error && <ErrorState message={categories.error} onRetry={retry} sx={{ mb: 2 }} />}

          {chips?.length > 0 && (
            <Stack
              component="nav"
              aria-label={t('Categories')}
              direction="row"
              spacing={1}
              sx={{ mb: 3, pb: 1, overflowX: 'auto' }}
            >
              {chips.map((chip) => (
                <Chip
                  key={chip.id}
                  component={RouterLink}
                  to={chip.to}
                  clickable
                  label={chip.label}
                  color={chip.selected ? 'primary' : 'default'}
                  variant={chip.selected ? 'filled' : 'outlined'}
                  aria-current={chip.selected ? 'page' : undefined}
                  sx={{ flexShrink: 0 }}
                />
              ))}
            </Stack>
          )}

          {categoryId &&
            (!loading && result.error ? (
              <ErrorState message={result.error} onRetry={retry} />
            ) : !loading && result.products.length === 0 ? (
              <EmptyState
                icon={<Category />}
                title={t('No products found in this category')}
                action={
                  <Button variant="outlined" component={RouterLink} to="/search">
                    {t('Browse all products')}
                  </Button>
                }
              />
            ) : (
              <ProductGrid products={result.products} loading={loading} />
            ))}

          {!loading && totalPages > 1 && (
            <Box sx={{ display: 'flex', justifyContent: 'center', mt: 4 }}>
              <Pagination
                count={totalPages}
                page={page}
                onChange={(event, value) => {
                  updateParams({ page: String(value) });
                  window.scrollTo({ top: 0, behavior: 'smooth' });
                }}
                color="primary"
              />
            </Box>
          )}
        </Container>
      </Box>
    </Page>
  );
};

export default CategoryPage;
