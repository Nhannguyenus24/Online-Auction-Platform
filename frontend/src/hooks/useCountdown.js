import { useNow } from './useNow';
import { useTranslation } from '../i18n/useTranslation';
import { URGENT_MS, formatRemaining, getRemainingMs } from '../utils/countdown';

/** Live countdown for an auction end time. */
export const useCountdown = (endTime) => {
  const now = useNow();
  const { t } = useTranslation();
  const ms = getRemainingMs(endTime, now);

  return {
    text: formatRemaining(ms, t),
    isEnded: ms !== null && ms <= 0,
    isUrgent: ms !== null && ms > 0 && ms <= URGENT_MS,
  };
};
