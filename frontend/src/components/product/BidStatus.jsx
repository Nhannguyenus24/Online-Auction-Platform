import { Alert } from '@mui/material';
import { useTranslation } from '../../i18n/useTranslation';

/** 'leading' | 'outbid' | null, from the signed-in user's point of view. */
export default function BidStatus({ status, isEnded }) {
  const { t } = useTranslation();
  if (!status) return null;

  const leading = status === 'leading';
  const text = isEnded
    ? leading
      ? 'You won this auction!'
      : 'This auction has ended. You did not win.'
    : leading
      ? "You're leading this auction"
      : "You've been outbid. Bid again to take the lead.";

  return (
    <Alert severity={leading ? 'success' : isEnded ? 'info' : 'warning'} role="status">
      {t(text)}
    </Alert>
  );
}
