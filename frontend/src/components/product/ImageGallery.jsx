import { useState } from 'react';
import { Box, ButtonBase, Card, IconButton } from '@mui/material';
import { ChevronLeft, ChevronRight } from '@mui/icons-material';
import ProductImage from '../ProductImage';
import { useTranslation } from '../../i18n/useTranslation';

const arrowSx = (side) => ({
  position: 'absolute',
  [side]: 8,
  top: '50%',
  transform: 'translateY(-50%)',
  bgcolor: 'rgba(255,255,255,0.9)',
  '&:hover': { bgcolor: 'common.white' },
});

const ImageGallery = ({ images, title }) => {
  const { t } = useTranslation();
  const [selected, setSelected] = useState(0);
  const move = (step) => setSelected((prev) => (prev + step + images.length) % images.length);

  return (
    <Card variant="outlined">
      <Box sx={{ position: 'relative' }}>
        <ProductImage
          key={images[selected]}
          src={images[selected]}
          alt={title}
          loading="eager"
          sx={{
            display: 'block',
            width: '100%',
            height: { xs: 300, md: 480 },
            objectFit: 'contain',
            bgcolor: 'grey.100',
          }}
        />
        {images.length > 1 && (
          <>
            <IconButton onClick={() => move(-1)} aria-label={t('Previous image')} sx={arrowSx('left')}>
              <ChevronLeft />
            </IconButton>
            <IconButton onClick={() => move(1)} aria-label={t('Next image')} sx={arrowSx('right')}>
              <ChevronRight />
            </IconButton>
          </>
        )}
      </Box>
      {images.length > 1 && (
        <Box sx={{ p: 1.5, display: 'flex', gap: 1, overflowX: 'auto' }}>
          {images.map((image, index) => (
            <ButtonBase
              key={image}
              onClick={() => setSelected(index)}
              aria-label={t('Show image {n}', { n: index + 1 })}
              aria-current={selected === index}
              sx={{
                flexShrink: 0,
                borderRadius: 1,
                overflow: 'hidden',
                border: 2,
                borderColor: selected === index ? 'primary.main' : 'divider',
              }}
            >
              <ProductImage src={image} sx={{ width: 72, height: 72 }} />
            </ButtonBase>
          ))}
        </Box>
      )}
    </Card>
  );
};

export default ImageGallery;
