import { Box, Typography } from '@mui/material';

const EmptyState = ({ icon, title, description, action }) => (
  <Box sx={{ textAlign: 'center', py: 8, px: 3 }}>
    {icon && (
      <Box sx={{ color: 'grey.400', mb: 2, '& svg': { fontSize: 64 } }} aria-hidden>
        {icon}
      </Box>
    )}
    <Typography variant="h6" component="p" gutterBottom>
      {title}
    </Typography>
    {description && (
      <Typography variant="body2" sx={{
        color: "text.secondary"
      }}>
        {description}
      </Typography>
    )}
    {action && <Box sx={{ mt: 3 }}>{action}</Box>}
  </Box>
);

export default EmptyState;
