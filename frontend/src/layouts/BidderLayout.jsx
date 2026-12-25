import {
  Chat,
  Favorite,
  History,
  Home,
  Person,
  ShoppingBag,
  Storefront,
} from '@mui/icons-material';
import DashboardLayout from './DashboardLayout';
import Header from './Header';

const MENU_ITEMS = [
  { title: 'Dashboard', path: '/bidder/home', icon: <Home /> },
  { title: 'Watchlist', path: '/bidder/watchlist', icon: <Favorite /> },
  { title: 'Auction History', path: '/bidder/auction-history', icon: <History /> },
  { title: 'My Orders', path: '/bidder/orders', icon: <ShoppingBag /> },
  { title: 'Chat', path: '/bidder/chat', icon: <Chat /> },
  { title: 'Profile', path: '/bidder/profile', icon: <Person /> },
  { title: 'Become a Seller', path: '/bidder/form-request', icon: <Storefront /> },
];

const BidderLayout = () => <DashboardLayout title="Bidder" items={MENU_ITEMS} header={<Header />} />;

export default BidderLayout;
