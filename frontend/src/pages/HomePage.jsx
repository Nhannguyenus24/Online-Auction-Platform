import { useEffect, useState } from "react";
import { Link as RouterLink } from "react-router-dom";
import { Box, Button, ButtonBase, Container, Skeleton, Stack, Typography } from "@mui/material";
import { AccessTime, ArrowForward, Gavel, LocalOffer } from "@mui/icons-material";
import EmptyState from "../components/EmptyState";
import ErrorState from "../components/ErrorState";
import Page from "../components/Page";
import ProductGrid from "../components/ProductGrid";
import { useTranslation } from "../i18n/useTranslation";
import { categoryApi } from "../services/categoryApi";
import { productApi } from "../services/productApi";

// Promotional banners
const banners = [
  {
    id: 1,
    title: "Black Friday Auction",
    subtitle: "Exclusive deals up to 70% off",
    image:
      "https://images.unsplash.com/photo-1607082348824-0a96f2a4b9da?w=1200",
    backgroundColor: "#1a1a2e",
    textColor: "white",
  },
  {
    id: 2,
    title: "Luxury Watch Collection",
    subtitle: "Premium timepieces from top brands",
    image:
      "https://images.unsplash.com/photo-1523170335258-f5ed11844a49?w=1200",
    backgroundColor: "#0f4c75",
    textColor: "white",
  },
  {
    id: 3,
    title: "Tech Gadgets Auction",
    subtitle: "Latest electronics at unbeatable prices",
    image:
      "https://images.unsplash.com/photo-1496181133206-80ce9b88a853?w=1200",
    backgroundColor: "#2c3e50",
    textColor: "white",
  },
];

// Category icons mapping
const categoryIcons = {
  'Electronics': '💻',
  'Fashion': '👗',
  'Home & Living': '🏠',
  'Collectibles': '🎨',
  'Sports': '⚽',
  'Books': '📚',
  'Toys': '🎮',
  'Art': '🎨',
  'Jewelry': '💎',
  'Vehicles': '🚗',
};

// Category gradients
const categoryGradients = [
  "linear-gradient(135deg, #667eea 0%, #764ba2 100%)",
  "linear-gradient(135deg, #f093fb 0%, #f5576c 100%)",
  "linear-gradient(135deg, #4facfe 0%, #00f2fe 100%)",
  "linear-gradient(135deg, #fa709a 0%, #fee140 100%)",
  "linear-gradient(135deg, #30cfd0 0%, #330867 100%)",
  "linear-gradient(135deg, #a8edea 0%, #fed6e3 100%)",
];

const Banner = () => {
  const { t } = useTranslation();
  const [current, setCurrent] = useState(0);
  const banner = banners[current];

  return (
    <Box
      component="section"
      aria-label={t("Featured")}
      sx={{ position: "relative", bgcolor: banner.backgroundColor, overflow: "hidden" }}
    >
      <Box
        component="img"
        src={banner.image}
        alt=""
        sx={{ position: "absolute", inset: 0, width: "100%", height: "100%", objectFit: "cover" }}
      />
      {/* Darken the photo so the text stays readable */}
      <Box sx={{ position: "absolute", inset: 0, bgcolor: "rgba(0,0,0,0.5)" }} />
      <Container
        maxWidth="xl"
        sx={{
          position: "relative",
          color: "common.white",
          minHeight: { xs: 260, md: 380 },
          display: "flex",
          flexDirection: "column",
          justifyContent: "center",
          py: 6,
        }}
      >
        <Typography
          variant="h2"
          component="h1"
          sx={{
            fontWeight: "bold",
            fontSize: { xs: "1.75rem", md: "3rem" },
            mb: 1
          }}>
          {t(banner.title)}
        </Typography>
        <Typography sx={{ fontSize: { xs: "1rem", md: "1.35rem" }, mb: 3 }}>
          {t(banner.subtitle)}
        </Typography>
        <Stack direction="row" spacing={2}>
          <Button variant="contained" size="large" component={RouterLink} to="/search">
            {t("Browse auctions")}
          </Button>
          <Button
            variant="outlined"
            color="inherit"
            size="large"
            component={RouterLink}
            to="/how-to-bid"
          >
            {t("How to Bid")}
          </Button>
        </Stack>
        <Stack
          direction="row"
          spacing={1}
          sx={{ position: "absolute", bottom: 12, left: "50%", transform: "translateX(-50%)" }}
        >
          {banners.map((item, index) => (
            <ButtonBase
              key={item.id}
              onClick={() => setCurrent(index)}
              aria-label={t("Show banner {n}", { n: index + 1 })}
              aria-current={current === index}
              sx={{ width: 32, height: 24 }}
            >
              <Box
                sx={{
                  width: current === index ? 28 : 12,
                  height: 8,
                  borderRadius: 4,
                  bgcolor: current === index ? "common.white" : "rgba(255,255,255,0.6)",
                  transition: "width 0.2s",
                }}
              />
            </ButtonBase>
          ))}
        </Stack>
      </Container>
    </Box>
  );
};

const CategorySection = () => {
  const { t } = useTranslation();
  const [categories, setCategories] = useState(null);

  useEffect(() => {
    let cancelled = false;
    categoryApi
      .getCategories()
      .then((response) => !cancelled && setCategories((response.data || []).slice(0, 6)))
      .catch(() => !cancelled && setCategories([]));
    return () => {
      cancelled = true;
    };
  }, []);

  if (categories?.length === 0) return null;

  return (
    <Container maxWidth="xl" component="section" sx={{ pt: { xs: 4, md: 6 } }}>
      <Typography
        variant="h5"
        component="h2"
        sx={{
          fontWeight: "bold",
          mb: 2
        }}>
        {t("Browse Categories")}
      </Typography>
      <Box
        sx={{
          display: "grid",
          gap: 2,
          gridTemplateColumns: { xs: "repeat(2, 1fr)", sm: "repeat(3, 1fr)", lg: "repeat(6, 1fr)" },
        }}
      >
        {categories
          ? categories.map((category, index) => (
              <ButtonBase
                key={category.id}
                component={RouterLink}
                to={`/category/${category.id}`}
                focusRipple
                sx={{
                  height: { xs: 110, md: 140 },
                  p: 1,
                  borderRadius: 2,
                  flexDirection: "column",
                  gap: 1,
                  color: "common.white",
                  background: categoryGradients[index % categoryGradients.length],
                  textShadow: "0 1px 3px rgba(0,0,0,0.6)",
                  "&:hover": { boxShadow: 4 },
                }}
              >
                <Box component="span" sx={{ fontSize: "2rem" }} aria-hidden>
                  {categoryIcons[category.name] || "📦"}
                </Box>
                <Typography
                  component="span"
                  sx={{
                    fontWeight: "bold",
                    textAlign: "center"
                  }}>
                  {category.name}
                </Typography>
              </ButtonBase>
            ))
          : Array.from({ length: 6 }, (_, index) => (
              <Skeleton key={index} variant="rounded" sx={{ height: { xs: 110, md: 140 } }} />
            ))}
      </Box>
    </Container>
  );
};

const ProductSection = ({ icon, title, subtitle, sort, load }) => {
  const { t } = useTranslation();
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState({ loading: true, products: [], error: "" });

  useEffect(() => {
    let cancelled = false;
    const refresh = () =>
      load()
        .then((response) => {
          if (!cancelled) setState({ loading: false, products: response.products || [], error: "" });
        })
        .catch(() => {
          if (cancelled) return;
          // A failed background refresh keeps the products already on screen
          setState((prev) =>
            prev.products.length > 0
              ? prev
              : { loading: false, products: [], error: "Failed to load products. Please try again later." }
          );
        });

    refresh();
    const timer = setInterval(refresh, REFRESH_MS);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [load, attempt]);

  const retry = () => {
    setState({ loading: true, products: [], error: "" });
    setAttempt((n) => n + 1);
  };

  return (
    <Container maxWidth="xl" component="section" sx={{ py: { xs: 3, md: 4 } }}>
      <Stack
        direction="row"
        spacing={2}
        sx={{
          justifyContent: "space-between",
          alignItems: "center",
          mb: 2
        }}>
        <Stack direction="row" spacing={1.5} sx={{
          alignItems: "center"
        }}>
          {icon}
          <Box>
            <Typography variant="h5" component="h2" sx={{
              fontWeight: "bold"
            }}>
              {t(title)}
            </Typography>
            <Typography variant="body2" sx={{
              color: "text.secondary"
            }}>
              {t(subtitle)}
            </Typography>
          </Box>
        </Stack>
        <Button
          component={RouterLink}
          to={`/search?sort=${sort}`}
          endIcon={<ArrowForward />}
          sx={{ flexShrink: 0 }}
        >
          {t("View all")}
        </Button>
      </Stack>
      {state.error ? (
        <ErrorState message={state.error} onRetry={retry} />
      ) : !state.loading && state.products.length === 0 ? (
        <EmptyState title={t("No products available")} />
      ) : (
        <ProductGrid products={state.products} loading={state.loading} skeletonCount={5} />
      )}
    </Container>
  );
};

const REFRESH_MS = 60000;

const loadEndingSoon = () => productApi.getTopEndingProducts(5);
const loadMostBids = () => productApi.getTopBidCountProducts(5);
const loadHighestPrice = () => productApi.getTopPriceProducts(5);

const HomePage = () => {
  const { t } = useTranslation();

  return (
    <Page title={t("Home - Online Auction Platform")}>
      <Box sx={{ bgcolor: "grey.50", minHeight: "100vh", pb: 4 }}>
        <Banner />
        <CategorySection />
        <ProductSection
          icon={<AccessTime sx={{ fontSize: 32, color: "error.main" }} />}
          title={t('Ending Soon')}
          subtitle={t('Don\'t miss out on these auctions')}
          sort="ENDING_SOON_DESC"
          load={loadEndingSoon}
        />
        <ProductSection
          icon={<Gavel sx={{ fontSize: 32, color: "primary.main" }} />}
          title={t('Most Popular')}
          subtitle={t('Trending auctions with the most bids')}
          sort="MOST_BIDS"
          load={loadMostBids}
        />
        <ProductSection
          icon={<LocalOffer sx={{ fontSize: 32, color: "success.main" }} />}
          title={t('Highest Prices')}
          subtitle={t('The most valuable items on auction')}
          sort="PRICE_DESC"
          load={loadHighestPrice}
        />
      </Box>
    </Page>
  );
};

export default HomePage;
