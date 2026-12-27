import { useCallback, useEffect, useState } from 'react';
import { Link as RouterLink, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import {
  AppBar,
  Avatar,
  Badge,
  Box,
  Button,
  Container,
  Divider,
  Drawer,
  IconButton,
  InputAdornment,
  Link,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  ListSubheader,
  Menu,
  MenuItem,
  Stack,
  TextField,
  Toolbar,
  Tooltip,
  Typography,
} from '@mui/material';
import {
  AttachMoney,
  Category,
  Dashboard,
  FavoriteBorder,
  Gavel,
  KeyboardArrowDown,
  Logout,
  Menu as MenuIcon,
  Notifications,
  Person,
  Search,
  Security,
  ShoppingBag,
} from '@mui/icons-material';
import LanguageSwitch from '../components/LanguageSwitch';
import NotificationMenu from '../components/NotificationMenu';
import WatchlistMenu from '../components/WatchlistMenu';
import { useAuth } from '../hooks/useAuth';
import { useTranslation } from '../i18n/useTranslation';
import { categoryApi } from '../services/categoryApi';
import { notificationApi } from '../services/notificationApi';
import { WATCHLIST_CHANGED, watchlistApi } from '../services/watchlistApi';
import { authApi } from '../utils/api';
import { loginPathFor } from '../utils/returnTo';

const SECURITY_LINK = { label: 'Two-step login', to: '/security', icon: <Security fontSize="small" /> };
const ACCOUNT_LINKS = {
  bidder: [
    { label: 'Dashboard', to: '/bidder/home', icon: <Dashboard fontSize="small" /> },
    { label: 'My Orders', to: '/bidder/orders', icon: <ShoppingBag fontSize="small" /> },
    { label: 'Profile', to: '/bidder/profile', icon: <Person fontSize="small" /> },
    SECURITY_LINK,
  ],
  seller: [{ label: 'Seller Dashboard', to: '/seller/home', icon: <AttachMoney fontSize="small" /> }, SECURITY_LINK],
  admin: [{ label: 'Admin Dashboard', to: '/admin/dashboard', icon: <Dashboard fontSize="small" /> }, SECURITY_LINK],
};

const getRole = (user) =>
  String(user?.roleName || user?.role || user?.roles?.[0] || '')
    .toLowerCase()
    .replace(/^role_/, '');

const SearchBox = ({ initialValue, onDone, autoFocus = false }) => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [query, setQuery] = useState(initialValue);

  const handleSubmit = (event) => {
    event.preventDefault();
    const text = query.trim();
    navigate(text ? `/search?q=${encodeURIComponent(text)}` : '/search');
    onDone?.();
  };

  return (
    <Box component="form" role="search" onSubmit={handleSubmit} sx={{ width: '100%' }}>
      <TextField
        fullWidth
        size="small"
        autoFocus={autoFocus}
        placeholder={t('Search for products...')}
        value={query}
        onChange={(event) => setQuery(event.target.value)}
        slotProps={{
          htmlInput: { 'aria-label': t('Search for products...'), enterKeyHint: 'search' },
          input: {
            startAdornment: (
              <InputAdornment position="start">
                <Search color="action" />
              </InputAdornment>
            ),
            sx: { bgcolor: 'grey.50' },
          },
        }}
      />
    </Box>
  );
};

const Header = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams] = useSearchParams();
  const { isAuthenticated, user, logout: authLogout } = useAuth();

  const userName = user?.fullName || user?.name || '';
  const role = getRole(user);
  const accountLinks = ACCOUNT_LINKS[role] || [];
  const urlQuery = location.pathname === '/search' ? searchParams.get('q') || '' : '';

  const [anchorElUser, setAnchorElUser] = useState(null);
  const [anchorElNotif, setAnchorElNotif] = useState(null);
  const [anchorElWatchlist, setAnchorElWatchlist] = useState(null);
  const [anchorElCategory, setAnchorElCategory] = useState(null);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [mobileSearchOpen, setMobileSearchOpen] = useState(false);

  const [categories, setCategories] = useState([]);
  const [notifications, setNotifications] = useState({ loading: true, items: [], unread: 0 });
  const [watchlist, setWatchlist] = useState({ loading: true, items: [], total: 0 });

  useEffect(() => {
    categoryApi
      .getCategories()
      .then((response) => setCategories(response.data || []))
      .catch((error) => console.error('Error fetching categories:', error));
  }, []);

  useEffect(() => {
    if (!isAuthenticated) return;
    notificationApi
      .getUserNotifications()
      .then((response) =>
        setNotifications({ loading: false, items: response.data || [], unread: response.unreadCount || 0 })
      )
      .catch(() => setNotifications({ loading: false, items: [], unread: 0 }));
  }, [isAuthenticated]);

  const fetchWatchlist = useCallback(() => {
    // Only a short preview is shown in the menu
    watchlistApi
      .getWatchlist(1, 5, 'active')
      .then((response) =>
        setWatchlist({
          loading: false,
          items: response.data || [],
          total: response.pageInfo?.totalItems || response.data?.length || 0,
        })
      )
      .catch(() => setWatchlist({ loading: false, items: [], total: 0 }));
  }, []);

  useEffect(() => {
    if (!isAuthenticated) return undefined;
    fetchWatchlist();
    window.addEventListener(WATCHLIST_CHANGED, fetchWatchlist);
    return () => window.removeEventListener(WATCHLIST_CHANGED, fetchWatchlist);
  }, [isAuthenticated, fetchWatchlist]);

  const handleLogout = async () => {
    setAnchorElUser(null);
    setMobileMenuOpen(false);
    try {
      await authApi.logout();
    } catch (error) {
      console.error('Logout error:', error);
    } finally {
      await authLogout();
      navigate('/');
    }
  };

  const handleMarkAsRead = async (notificationId) => {
    const setRead = (isRead) =>
      setNotifications((prev) => ({
        ...prev,
        unread: Math.max(0, prev.unread + (isRead ? -1 : 1)),
        items: prev.items.map((item) => (item.id === notificationId ? { ...item, isRead } : item)),
      }));

    setRead(true); // Show it immediately, undo if the request fails
    try {
      await notificationApi.markAsRead(notificationId);
    } catch (error) {
      console.error('Error marking notification as read:', error);
      setRead(false);
    }
  };

  const handleLogin = () => navigate(loginPathFor(location), { state: location.state });
  const closeMobileMenu = () => setMobileMenuOpen(false);

  return (
    <AppBar
      position="sticky"
      elevation={0}
      sx={{ bgcolor: 'background.paper', color: 'text.primary', borderBottom: 1, borderColor: 'divider' }}
    >
      <Container maxWidth="xl">
        <Toolbar disableGutters sx={{ minHeight: { xs: 60, md: 70 }, gap: { xs: 0.5, md: 2 } }}>
          <IconButton
            onClick={() => setMobileMenuOpen(true)}
            aria-label={t('Open menu')}
            edge="start"
            sx={{ display: { lg: 'none' } }}
          >
            <MenuIcon />
          </IconButton>

          <Link
            component={RouterLink}
            to="/"
            underline="none"
            aria-label="AuctionHub"
            sx={{ display: 'flex', alignItems: 'center', gap: 1 }}
          >
            <Gavel sx={{ fontSize: 30 }} />
            <Typography
              variant="h5"
              component="span"
              sx={{
                fontWeight: "bold",
                display: { xs: 'none', sm: 'block' }
              }}>
              AuctionHub
            </Typography>
          </Link>

          <Button
            onClick={(event) => setAnchorElCategory(event.currentTarget)}
            startIcon={<Category />}
            endIcon={<KeyboardArrowDown />}
            color="inherit"
            aria-haspopup="menu"
            sx={{ display: { xs: 'none', lg: 'flex' } }}
          >
            {t('Categories')}
          </Button>

          <Box sx={{ flexGrow: 1, maxWidth: 600, display: { xs: 'none', md: 'block' } }}>
            <SearchBox key={urlQuery} initialValue={urlQuery} />
          </Box>

          <Box sx={{ ml: 'auto', display: 'flex', alignItems: 'center', gap: { xs: 0, sm: 1 } }}>
            <IconButton
              onClick={() => setMobileSearchOpen((prev) => !prev)}
              aria-label={t('Search')}
              aria-expanded={mobileSearchOpen}
              sx={{ display: { md: 'none' } }}
            >
              <Search />
            </IconButton>
            <LanguageSwitch sx={{ display: { xs: 'none', lg: 'flex' } }} />

            {isAuthenticated ? (
              <>
                <Tooltip title={t('Notifications')}>
                  <IconButton
                    color="inherit"
                    onClick={(event) => setAnchorElNotif(event.currentTarget)}
                    aria-label={t('Notifications ({n} unread)', { n: notifications.unread })}
                  >
                    <Badge badgeContent={notifications.unread} color="error">
                      <Notifications />
                    </Badge>
                  </IconButton>
                </Tooltip>
                <Tooltip title={t('Watchlist')}>
                  <IconButton
                    color="inherit"
                    onClick={(event) => setAnchorElWatchlist(event.currentTarget)}
                    aria-label={t('Watchlist ({n} items)', { n: watchlist.total })}
                  >
                    <Badge badgeContent={watchlist.total} color="primary">
                      <FavoriteBorder />
                    </Badge>
                  </IconButton>
                </Tooltip>
                <Button
                  color="inherit"
                  onClick={(event) => setAnchorElUser(event.currentTarget)}
                  aria-haspopup="menu"
                  aria-label={t('Account menu')}
                  sx={{ minWidth: 0 }}
                >
                  <Avatar src={user?.avatar || ''} alt="" sx={{ width: 34, height: 34 }}>
                    {userName ? userName.charAt(0).toUpperCase() : 'U'}
                  </Avatar>
                  <Typography
                    variant="body2"
                    noWrap
                    sx={{
                      fontWeight: 600,
                      ml: 1,
                      maxWidth: 140,
                      display: { xs: 'none', lg: 'block' }
                    }}>
                    {userName}
                  </Typography>
                </Button>
              </>
            ) : (
              <>
                <Button variant="outlined" size="small" onClick={handleLogin}>
                  {t('Login')}
                </Button>
                <Button
                  variant="contained"
                  size="small"
                  component={RouterLink}
                  to="/auth/register"
                  sx={{ display: { xs: 'none', sm: 'inline-flex' } }}
                >
                  {t('Sign Up')}
                </Button>
              </>
            )}
          </Box>
        </Toolbar>

        {mobileSearchOpen && (
          <Box sx={{ pb: 1.5, display: { md: 'none' } }}>
            <SearchBox
              key={urlQuery}
              initialValue={urlQuery}
              autoFocus
              onDone={() => setMobileSearchOpen(false)}
            />
          </Box>
        )}
      </Container>

      {/* Phone and tablet menu */}
      <Drawer open={mobileMenuOpen} onClose={closeMobileMenu} slotProps={{ paper: { sx: { width: 290 } } }}>
        <Stack
          direction="row"
          sx={{
            justifyContent: "space-between",
            alignItems: "center",
            p: 2
          }}>
          <Typography variant="h6" component="p" sx={{
            fontWeight: "bold"
          }}>
            AuctionHub
          </Typography>
          <LanguageSwitch />
        </Stack>
        <Divider />
        <List component="nav" onClick={closeMobileMenu}>
          {accountLinks.map((link) => (
            <ListItemButton key={link.to} component={RouterLink} to={link.to}>
              <ListItemIcon sx={{ minWidth: 36 }}>{link.icon}</ListItemIcon>
              <ListItemText primary={t(link.label)} />
            </ListItemButton>
          ))}
          {!isAuthenticated && (
            <ListItemButton component={RouterLink} to="/auth/register">
              <ListItemText primary={t('Sign Up')} />
            </ListItemButton>
          )}
          <ListItemButton component={RouterLink} to="/search">
            <ListItemText primary={t('All Products')} />
          </ListItemButton>
          <ListItemButton component={RouterLink} to="/how-to-bid">
            <ListItemText primary={t('How to Bid')} />
          </ListItemButton>
          <ListSubheader>{t('Categories')}</ListSubheader>
          {categories.map((category) => (
            <ListItemButton key={category.id} component={RouterLink} to={`/category/${category.id}`}>
              <ListItemText primary={category.name} />
            </ListItemButton>
          ))}
        </List>
        {isAuthenticated && (
          <>
            <Divider />
            <ListItemButton onClick={handleLogout} sx={{ color: 'error.main', flexGrow: 0 }}>
              <ListItemText primary={t('Logout')} />
            </ListItemButton>
          </>
        )}
      </Drawer>

      <Menu
        anchorEl={anchorElUser}
        open={Boolean(anchorElUser)}
        onClose={() => setAnchorElUser(null)}
        slotProps={{ paper: { sx: { mt: 1, minWidth: 220 } } }}
      >
        <Typography variant="subtitle2" sx={{ px: 2, py: 1 }}>
          {userName}
        </Typography>
        <Divider />
        {accountLinks.map((link) => (
          <MenuItem key={link.to} component={RouterLink} to={link.to} onClick={() => setAnchorElUser(null)}>
            <ListItemIcon>{link.icon}</ListItemIcon>
            <ListItemText>{t(link.label)}</ListItemText>
          </MenuItem>
        ))}
        <Divider />
        <MenuItem onClick={handleLogout} sx={{ color: 'error.main' }}>
          <ListItemIcon>
            <Logout fontSize="small" color="error" />
          </ListItemIcon>
          <ListItemText>{t('Logout')}</ListItemText>
        </MenuItem>
      </Menu>

      <NotificationMenu
        anchorEl={anchorElNotif}
        open={Boolean(anchorElNotif)}
        onClose={() => setAnchorElNotif(null)}
        notifications={notifications.items}
        loading={notifications.loading}
        onMarkAsRead={handleMarkAsRead}
      />

      <WatchlistMenu
        anchorEl={anchorElWatchlist}
        open={Boolean(anchorElWatchlist)}
        onClose={() => setAnchorElWatchlist(null)}
        items={watchlist.items}
        itemCount={watchlist.total}
        loading={watchlist.loading}
        showFullLink={role === 'bidder'}
      />

      {/* Every category and subcategory is visible, so nothing depends on hovering */}
      <Menu
        anchorEl={anchorElCategory}
        open={Boolean(anchorElCategory)}
        onClose={() => setAnchorElCategory(null)}
        slotProps={{ paper: { sx: { mt: 1, minWidth: 260, maxHeight: '70vh' } } }}
      >
        {categories.flatMap((category) => [
          <MenuItem
            key={category.id}
            component={RouterLink}
            to={`/category/${category.id}`}
            onClick={() => setAnchorElCategory(null)}
            sx={{ fontWeight: 700 }}
          >
            {category.name}
          </MenuItem>,
          ...(category.children || []).map((child) => (
            <MenuItem
              key={`${category.id}-${child.id}`}
              component={RouterLink}
              to={`/category/${category.id}/${child.id}`}
              onClick={() => setAnchorElCategory(null)}
              dense
              sx={{ pl: 4 }}
            >
              {child.name}
            </MenuItem>
          )),
        ])}
      </Menu>
    </AppBar>
  );
};

export default Header;
