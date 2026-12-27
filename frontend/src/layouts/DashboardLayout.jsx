import { useState } from 'react';
import { NavLink, Outlet, Link as RouterLink, useLocation } from 'react-router-dom';
import {
  Box,
  Drawer,
  IconButton,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
  Tooltip,
  Typography,
  alpha,
} from '@mui/material';
import { ArrowBack, Menu as MenuIcon } from '@mui/icons-material';
import LanguageSwitch from '../components/LanguageSwitch';
import { useTranslation } from '../i18n/useTranslation';

const DRAWER_WIDTH = 260;
const COLLAPSED_WIDTH = 70;
const HEADER_HEIGHT = 70;

const NavItems = ({ items, collapsed = false, onNavigate }) => {
  const { t } = useTranslation();
  const { pathname } = useLocation();

  return (
    <List component="nav" sx={{ px: collapsed ? 1 : 2, py: 2 }}>
      {items.map((item) => {
        const active = pathname === item.path || pathname.startsWith(`${item.path}/`);
        const title = t(item.title);
        return (
          <Tooltip key={item.path} title={collapsed ? title : ''} placement="right">
            <ListItemButton
              component={NavLink}
              to={item.path}
              onClick={onNavigate}
              selected={active}
              aria-label={collapsed ? title : undefined}
              sx={{
                borderRadius: 1.5,
                mb: 0.5,
                minHeight: 44,
                justifyContent: collapsed ? 'center' : 'flex-start',
                '&.Mui-selected': {
                  bgcolor: (theme) => alpha(theme.palette.primary.main, 0.1),
                },
              }}
            >
              <ListItemIcon
                sx={{
                  minWidth: collapsed ? 'auto' : 36,
                  color: active ? 'primary.main' : 'text.secondary',
                }}
              >
                {item.icon}
              </ListItemIcon>
              {!collapsed && (
                <ListItemText
                  primary={title}
                  slotProps={{
                    primary: {
                      sx: {
                        fontSize: '0.875rem',
                        fontWeight: active ? 600 : 400,
                        color: active ? 'primary.main' : 'text.primary',
                      },
                    },
                  }}
                />
              )}
            </ListItemButton>
          </Tooltip>
        );
      })}
    </List>
  );
};

/** Shared frame for bidder, seller and admin pages: sidebar on desktop, drawer on phones. */
const DashboardLayout = ({ title, items, header = null }) => {
  const { t } = useTranslation();
  const [collapsed, setCollapsed] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  const top = header ? HEADER_HEIGHT : 0;

  const homeButton = (
    <Tooltip title={t('Back to Home')}>
      <IconButton component={RouterLink} to="/" size="small" aria-label={t('Back to Home')}>
        <ArrowBack />
      </IconButton>
    </Tooltip>
  );

  return (
    <Box sx={{ minHeight: '100vh', bgcolor: 'background.default' }}>
      {header}

      {/* Phone: slim bar that opens the menu */}
      <Box
        sx={{
          display: { xs: 'flex', md: 'none' },
          alignItems: 'center',
          gap: 1,
          px: 2,
          py: 1,
          bgcolor: 'background.paper',
          borderBottom: 1,
          borderColor: 'divider',
        }}
      >
        <IconButton onClick={() => setMobileOpen(true)} aria-label={t('Open menu')} edge="start">
          <MenuIcon />
        </IconButton>
        <Typography
          variant="subtitle1"
          sx={{
            fontWeight: 700,
            flexGrow: 1
          }}>
          {t(title)}
        </Typography>
        {!header && homeButton}
      </Box>
      <Drawer
        open={mobileOpen}
        onClose={() => setMobileOpen(false)}
        sx={{ display: { md: 'none' }, '& .MuiDrawer-paper': { width: DRAWER_WIDTH } }}
      >
        <Typography variant="h6" sx={{ px: 3, pt: 2, fontWeight: 700 }}>
          {t(title)}
        </Typography>
        <NavItems items={items} onNavigate={() => setMobileOpen(false)} />
        <LanguageSwitch sx={{ px: 3 }} />
      </Drawer>

      <Box sx={{ display: 'flex' }}>
        {/* Desktop: sidebar that can collapse to icons */}
        <Box
          component="aside"
          sx={{
            display: { xs: 'none', md: 'flex' },
            flexDirection: 'column',
            width: collapsed ? COLLAPSED_WIDTH : DRAWER_WIDTH,
            flexShrink: 0,
            position: 'sticky',
            top,
            height: `calc(100vh - ${top}px)`,
            bgcolor: 'background.paper',
            borderRight: 1,
            borderColor: 'divider',
            overflowX: 'hidden',
            overflowY: 'auto',
            transition: 'width 0.2s',
          }}
        >
          <Box
            sx={{
              minHeight: 64,
              display: 'flex',
              alignItems: 'center',
              justifyContent: collapsed ? 'center' : 'space-between',
              px: collapsed ? 0 : 2,
              borderBottom: 1,
              borderColor: 'divider',
            }}
          >
            {!collapsed && (
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                {homeButton}
                <Typography variant="h6" sx={{
                  fontWeight: 700
                }}>
                  {t(title)}
                </Typography>
              </Box>
            )}
            <IconButton
              onClick={() => setCollapsed((prev) => !prev)}
              size="small"
              aria-label={collapsed ? t('Expand menu') : t('Collapse menu')}
              aria-expanded={!collapsed}
            >
              <MenuIcon />
            </IconButton>
          </Box>
          <NavItems items={items} collapsed={collapsed} />
          {!header && !collapsed && <LanguageSwitch sx={{ mt: 'auto', p: 2 }} />}
        </Box>

        <Box component="main" sx={{ flexGrow: 1, minWidth: 0, p: { xs: 0, sm: 2, md: 3 } }}>
          <Outlet />
        </Box>
      </Box>
    </Box>
  );
};

export default DashboardLayout;
