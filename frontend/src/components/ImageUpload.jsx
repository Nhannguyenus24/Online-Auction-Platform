import { useState } from 'react';
import { Box, Button, Chip, FormHelperText, IconButton, Typography } from '@mui/material';
import { CloudUpload, Delete } from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import { useTranslation } from '../i18n/useTranslation';
import { MIN_IMAGES, splitImageFiles } from '../utils/auctionForm';

let nextId = 0;

/** Choose or drop product photos. The first one is the main photo. */
const ImageUpload = ({ images, onChange, error }) => {
  const { t } = useTranslation();
  const { enqueueSnackbar } = useSnackbar();
  const [dragging, setDragging] = useState(false);

  const addFiles = (fileList) => {
    const { accepted, rejected } = splitImageFiles(Array.from(fileList));
    if (rejected.length > 0) {
      enqueueSnackbar(
        t('Skipped {names}. Use JPG, PNG or GIF up to 5MB.', { names: rejected.map((file) => file.name).join(', ') }),
        { variant: 'warning' }
      );
    }
    if (accepted.length > 0) {
      onChange([
        ...images,
        ...accepted.map((file) => ({ id: ++nextId, file, preview: URL.createObjectURL(file) })),
      ]);
    }
  };

  const remove = (image) => {
    URL.revokeObjectURL(image.preview);
    onChange(images.filter((item) => item.id !== image.id));
  };

  return (
    <Box>
      <Box
        onDragOver={(event) => {
          event.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(event) => {
          event.preventDefault();
          setDragging(false);
          addFiles(event.dataTransfer.files);
        }}
        sx={{
          p: 3,
          textAlign: 'center',
          border: '2px dashed',
          borderColor: error ? 'error.main' : dragging ? 'primary.main' : 'grey.400',
          bgcolor: dragging ? 'primary.lighter' : 'grey.50',
          borderRadius: 2,
        }}
      >
        <Button component="label" variant="outlined" startIcon={<CloudUpload />}>
          {t(images.length > 0 ? 'Add More Images' : 'Upload Images')}
          <Box
            component="input"
            type="file"
            accept="image/jpeg,image/png,image/gif"
            multiple
            onChange={(event) => {
              addFiles(event.target.files);
              event.target.value = ''; // Allow choosing the same file again
            }}
            sx={{ position: 'absolute', width: 1, height: 1, opacity: 0 }}
          />
        </Button>
        <Typography
          variant="body2"
          sx={{
            color: "text.secondary",
            mt: 1
          }}>
          {t('Click to select or drag and drop images here')}
        </Typography>
        <Typography variant="caption" sx={{
          color: "text.secondary"
        }}>
          {t('JPG, PNG or GIF, up to 5MB each')}
        </Typography>
      </Box>

      {error && <FormHelperText error>{t(error)}</FormHelperText>}
      <Typography
        variant="body2"
        role="status"
        sx={{ color: images.length >= MIN_IMAGES ? 'success.main' : 'text.secondary', my: 1.5 }}
      >
        {t('{n} images added (at least {min} needed)', { n: images.length, min: MIN_IMAGES })}
      </Typography>

      <Box sx={{ display: 'grid', gap: 2, gridTemplateColumns: 'repeat(auto-fill, minmax(130px, 1fr))' }}>
        {images.map((image, index) => (
          <Box key={image.id} sx={{ position: 'relative' }}>
            <Box
              component="img"
              src={image.preview}
              alt={image.file.name}
              sx={{ width: '100%', aspectRatio: '1', objectFit: 'cover', borderRadius: 1, display: 'block' }}
            />
            {index === 0 && (
              <Chip label={t('Main')} size="small" color="primary" sx={{ position: 'absolute', top: 6, left: 6 }} />
            )}
            <IconButton
              size="small"
              onClick={() => remove(image)}
              aria-label={t('Remove {name}', { name: image.file.name })}
              sx={{
                position: 'absolute',
                top: 6,
                right: 6,
                bgcolor: 'background.paper',
                '&:hover': { bgcolor: 'error.lighter' },
              }}
            >
              <Delete fontSize="small" />
            </IconButton>
          </Box>
        ))}
      </Box>
    </Box>
  );
};

export default ImageUpload;
