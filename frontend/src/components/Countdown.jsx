import { Box, Typography } from '@mui/material';
import { AccessTime } from '@mui/icons-material';
import { useCountdown } from '../hooks/useCountdown';

const Countdown = ({ endTime, variant = 'caption', showIcon = true, sx }) => {
  const { text, isEnded, isUrgent } = useCountdown(endTime);
  const color = isUrgent ? 'error.main' : isEnded ? 'text.secondary' : 'text.primary';

  return (
    <Box sx={{ display: 'inline-flex', alignItems: 'center', gap: 0.5, color, ...sx }}>
      {showIcon && <AccessTime sx={{ fontSize: 16 }} aria-hidden />}
      <Typography
        component="span"
        variant={variant}
        sx={{
          fontWeight: "bold",
          fontVariantNumeric: 'tabular-nums'
        }}>
        {text}
      </Typography>
    </Box>
  );
};

export default Countdown;
