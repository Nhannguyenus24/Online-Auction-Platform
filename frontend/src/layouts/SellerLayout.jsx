import { AddCircle, Chat, Home, Inventory, ListAlt, Person } from '@mui/icons-material';
import DashboardLayout from './DashboardLayout';
import Header from './Header';

const MENU_ITEMS = [
  { title: 'Dashboard', path: '/seller/home', icon: <Home /> },
  { title: 'Create Auction', path: '/seller/create-auction', icon: <AddCircle /> },
  { title: 'My Products', path: '/seller/products', icon: <Inventory /> },
  { title: 'Orders', path: '/seller/orders', icon: <ListAlt /> },
  { title: 'Chat', path: '/seller/chat', icon: <Chat /> },
  { title: 'Profile', path: '/seller/profile', icon: <Person /> },
];

const SellerLayout = () => <DashboardLayout title="Seller" items={MENU_ITEMS} header={<Header />} />;

export default SellerLayout;
