import { Category, Dashboard, Inventory, People } from '@mui/icons-material';
import DashboardLayout from './DashboardLayout';

const MENU_ITEMS = [
  { title: 'Dashboard', path: '/admin/dashboard', icon: <Dashboard /> },
  { title: 'Users', path: '/admin/users', icon: <People /> },
  { title: 'Products', path: '/admin/products', icon: <Inventory /> },
  { title: 'Categories', path: '/admin/categories', icon: <Category /> },
];

const AdminLayout = () => <DashboardLayout title="Admin" items={MENU_ITEMS} />;

export default AdminLayout;
