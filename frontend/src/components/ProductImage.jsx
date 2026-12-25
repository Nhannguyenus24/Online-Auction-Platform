import { Box } from '@mui/material';

const PLACEHOLDER = '/placeholder-image.svg';

/** Product picture that falls back to a local placeholder when missing or broken. */
const ProductImage = ({ src, alt = '', sx, ...other }) => (
  <Box
    component="img"
    src={src || PLACEHOLDER}
    alt={alt}
    loading="lazy"
    onError={(event) => {
      if (!event.currentTarget.src.endsWith(PLACEHOLDER)) {
        event.currentTarget.src = PLACEHOLDER;
      }
    }}
    sx={{ objectFit: 'cover', ...sx }}
    {...other}
  />
);

export default ProductImage;
