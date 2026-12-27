import { Chip } from '@mui/material';
import {
  AccessTime,
  Cancel,
  CheckCircle,
  ErrorOutlineOutlined,
  Inventory,
  LocalShipping,
  Payment,
} from '@mui/icons-material';
import { useTranslation } from '../i18n/useTranslation';

const STATUSES = {
  product: {
    active: { label: 'Active', color: 'success', icon: <CheckCircle /> },
    ended: { label: 'Ended', color: 'default', icon: <Cancel /> },
    pending: { label: 'Pending', color: 'warning', icon: <AccessTime /> },
    cancelled: { label: 'Cancelled', color: 'error', icon: <Cancel /> },
  },
  order: {
    pending: { label: 'Pending', color: 'warning', icon: <AccessTime /> },
    pending_payment: { label: 'Pending Payment', color: 'warning', icon: <AccessTime /> },
    paid: { label: 'Paid', color: 'info', icon: <Payment /> },
    processing: { label: 'Processing', color: 'info', icon: <Inventory /> },
    shipping: { label: 'Shipping', color: 'primary', icon: <LocalShipping /> },
    shipped: { label: 'Shipped', color: 'primary', icon: <LocalShipping /> },
    delivered: { label: 'Delivered', color: 'success', icon: <CheckCircle /> },
    completed: { label: 'Completed', color: 'success', icon: <CheckCircle /> },
    rated: { label: 'Rated', color: 'success', icon: <CheckCircle /> },
    cancelled: { label: 'Cancelled', color: 'error', icon: <Cancel /> },
  },
  payment: {
    completed: { label: 'Paid', color: 'success', icon: <CheckCircle /> },
    failed: { label: 'Failed', color: 'error', icon: <ErrorOutlineOutlined /> },
    pending: { label: 'Pending', color: 'warning', icon: <AccessTime /> },
  },
};

/** One status badge for products, orders and payments. */
const StatusChip = ({ type = 'product', status, sx, ...other }) => {
  const { t } = useTranslation();
  const key = String(status || '').toLowerCase();
  const fallback = type === 'payment' ? STATUSES.payment.pending : { label: status || 'Unknown', color: 'default' };
  const info = STATUSES[type][key] || (type === 'product' && STATUSES.order[key]) || fallback;

  return (
    <Chip
      icon={info.icon}
      label={t(info.label)}
      color={info.color}
      size="small"
      sx={{ fontWeight: 'bold', ...sx }}
      {...other}
    />
  );
};

export default StatusChip;
