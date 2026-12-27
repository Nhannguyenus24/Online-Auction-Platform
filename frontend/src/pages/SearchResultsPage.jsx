import { useEffect, useState } from 'react';
import { Link as RouterLink, useSearchParams } from 'react-router-dom';
import {
  Box,
  Breadcrumbs,
  Button,
  Container,
  FormControl,
  Grid,
  InputAdornment,
  InputLabel,
  Link,
  MenuItem,
  Pagination,
  Paper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import { NavigateNext, Search } from '@mui/icons-material';
import EmptyState from '../components/EmptyState';
import ErrorState from '../components/ErrorState';
import MoneyField from '../components/MoneyField';
import Page from '../components/Page';
import ProductGrid from '../components/ProductGrid';
import { useTranslation } from '../i18n/useTranslation';
import { productApi } from '../services/productApi';

const ITEMS_PER_PAGE = 20;
const DEFAULTS = { sort: 'ENDING_SOON_DESC', status: 'active', page: '1' };

const SORT_OPTIONS = [
  ['ENDING_SOON_DESC', 'Ending Soon'],
  ['ENDING_SOON_ASC', 'Ending Latest'],
  ['PRICE_ASC', 'Price: Low to High'],
  ['PRICE_DESC', 'Price: High to Low'],
  ['NEWEST_FIRST', 'Newest First'],
  ['OLDEST_FIRST', 'Oldest First'],
  ['MOST_BIDS', 'Most Bids'],
  ['MOST_VIEWS', 'Most Views'],
];

/** Text the user is still editing. Remounted (via key) whenever the URL changes. */
const SearchForm = ({ initial, onApply }) => {
  const { t } = useTranslation();
  const [draft, setDraft] = useState(initial);
  const invalidRange =
    draft.minPrice && draft.maxPrice && Number(draft.minPrice) > Number(draft.maxPrice);

  return (
    <Box
      component="form"
      role="search"
      onSubmit={(event) => {
        event.preventDefault();
        if (!invalidRange) onApply(draft);
      }}
    >
      <Grid container spacing={2} sx={{
        alignItems: "flex-start"
      }}>
        <Grid size={{ xs: 12, md: 5 }}>
          <TextField
            fullWidth
            size="small"
            label={t('Search for products...')}
            value={draft.q}
            onChange={(event) => setDraft({ ...draft, q: event.target.value })}
            slotProps={{
              input: {
                startAdornment: (
                  <InputAdornment position="start">
                    <Search />
                  </InputAdornment>
                ),
              },
            }}
          />
        </Grid>
        <Grid size={{ xs: 6, md: 2.5 }}>
          <MoneyField
            fullWidth
            size="small"
            label={t('Min Price')}
            value={draft.minPrice}
            onChange={(minPrice) => setDraft({ ...draft, minPrice })}
          />
        </Grid>
        <Grid size={{ xs: 6, md: 2.5 }}>
          <MoneyField
            fullWidth
            size="small"
            label={t('Max Price')}
            value={draft.maxPrice}
            onChange={(maxPrice) => setDraft({ ...draft, maxPrice })}
            error={Boolean(invalidRange)}
            helperText={invalidRange ? t('Must be higher than the minimum price') : ''}
          />
        </Grid>
        <Grid size={{ xs: 12, md: 2 }}>
          <Button type="submit" variant="contained" fullWidth sx={{ height: 40 }}>
            {t('Search')}
          </Button>
        </Grid>
      </Grid>
    </Box>
  );
};

const SearchResultsPage = () => {
  const { t } = useTranslation();
  const [searchParams, setSearchParams] = useSearchParams();
  const [result, setResult] = useState({ key: null, products: [], total: 0, totalPages: 0, error: '' });
  const [attempt, setAttempt] = useState(0);

  // The URL is the only source of truth, so back, refresh and shared links all work.
  const q = searchParams.get('q') || '';
  const sort = searchParams.get('sort') || DEFAULTS.sort;
  const status = searchParams.get('status') || DEFAULTS.status;
  const minPrice = searchParams.get('minPrice') || '';
  const maxPrice = searchParams.get('maxPrice') || '';
  const page = Math.max(1, parseInt(searchParams.get('page') || '1', 10) || 1);

  const requestKey = JSON.stringify([q, sort, status, minPrice, maxPrice, page, attempt]);
  const loading = result.key !== requestKey;
  const hasFilters = Boolean(q || minPrice || maxPrice || sort !== DEFAULTS.sort || status !== DEFAULTS.status);

  useEffect(() => {
    let cancelled = false;
    productApi
      .searchProducts(
        q,
        page,
        ITEMS_PER_PAGE,
        sort,
        status,
        minPrice ? Number(minPrice) : null,
        maxPrice ? Number(maxPrice) : null
      )
      .then((response) => {
        if (cancelled) return;
        const total = response.total || 0;
        setResult({
          key: requestKey,
          products: response.products || [],
          total,
          totalPages: response.pageInfo?.totalPages || Math.ceil(total / ITEMS_PER_PAGE),
          error: '',
        });
      })
      .catch(() => {
        if (cancelled) return;
        setResult({
          key: requestKey,
          products: [],
          total: 0,
          totalPages: 0,
          error: 'Failed to load products. Please try again later.',
        });
      });
    return () => {
      cancelled = true;
    };
  }, [requestKey, q, page, sort, status, minPrice, maxPrice]);

  // Any change other than paging goes back to the first page.
  const updateParams = (changes) => {
    const next = { q, sort, status, minPrice, maxPrice, page: '1', ...changes };
    setSearchParams(
      Object.fromEntries(Object.entries(next).filter(([key, value]) => value && value !== DEFAULTS[key]))
    );
  };

  const heading = q ? t('Search Results for "{query}"', { query: q }) : t('All Products');

  return (
    <Page title={heading}>
      <Box sx={{ bgcolor: 'grey.50', minHeight: '100vh', py: { xs: 2, md: 4 } }}>
        <Container maxWidth="xl">
          <Breadcrumbs separator={<NavigateNext fontSize="small" />} sx={{ mb: 2 }}>
            <Link component={RouterLink} to="/" color="inherit" underline="hover">
              {t('Home')}
            </Link>
            <Typography sx={{
              color: "text.primary"
            }}>{t('Search')}</Typography>
          </Breadcrumbs>

          <Paper variant="outlined" sx={{ p: 2, mb: 3 }}>
            <SearchForm
              key={`${q}|${minPrice}|${maxPrice}`}
              initial={{ q, minPrice, maxPrice }}
              onApply={(draft) => updateParams({ ...draft, q: draft.q.trim() })}
            />
          </Paper>

          <Stack
            direction={{ xs: 'column', md: 'row' }}
            spacing={2}
            sx={{
              justifyContent: "space-between",
              alignItems: { md: 'center' },
              mb: 3
            }}>
            <Box>
              <Typography variant="h5" component="h1" sx={{
                fontWeight: "bold"
              }}>
                {heading}
              </Typography>
              <Typography variant="body2" role="status" sx={{
                color: "text.secondary"
              }}>
                {loading ? t('Loading...') : t('{n} products found', { n: result.total })}
              </Typography>
            </Box>
            <Stack
              direction="row"
              spacing={1.5}
              useFlexGap
              sx={{
                alignItems: "center",
                flexWrap: "wrap"
              }}>
              {hasFilters && <Button onClick={() => setSearchParams({})}>{t('Clear filters')}</Button>}
              <FormControl size="small" sx={{ minWidth: 130 }}>
                <InputLabel id="search-status">{t('Status')}</InputLabel>
                <Select
                  labelId="search-status"
                  label={t('Status')}
                  value={status}
                  onChange={(event) => updateParams({ status: event.target.value })}
                >
                  <MenuItem value="active">{t('Active')}</MenuItem>
                  <MenuItem value="ended">{t('Ended')}</MenuItem>
                  <MenuItem value="all">{t('All')}</MenuItem>
                </Select>
              </FormControl>
              <FormControl size="small" sx={{ minWidth: 180 }}>
                <InputLabel id="search-sort">{t('Sort By')}</InputLabel>
                <Select
                  labelId="search-sort"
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
            </Stack>
          </Stack>

          {!loading && result.error ? (
            <ErrorState message={result.error} onRetry={() => setAttempt((n) => n + 1)} />
          ) : !loading && result.products.length === 0 ? (
            <Paper variant="outlined">
              <EmptyState
                icon={<Search />}
                title={t('No products found')}
                description={t('Try adjusting your filters or search for something else')}
                action={
                  hasFilters && (
                    <Button variant="outlined" onClick={() => setSearchParams({})}>
                      {t('Clear filters')}
                    </Button>
                  )
                }
              />
            </Paper>
          ) : (
            <ProductGrid products={result.products} loading={loading} cardProps={{ showViews: true, showStatus: status !== 'active' }} />
          )}

          {!loading && result.totalPages > 1 && (
            <Box sx={{ display: 'flex', justifyContent: 'center', mt: 4 }}>
              <Pagination
                count={result.totalPages}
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

export default SearchResultsPage;
