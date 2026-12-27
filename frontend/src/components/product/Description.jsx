import { useState } from 'react';
import { Box, Button, Card, CardContent, Stack, Typography } from '@mui/material';
import { useSnackbar } from 'notistack';
import RichTextEditor from '../RichTextEditor';
import { useTranslation } from '../../i18n/useTranslation';
import { productApi } from '../../services/productApi';
import { sanitizeHtml } from '../../utils/sanitizeHtml';

const Description = ({ productId, html, isSeller, onUpdated }) => {
  const { t } = useTranslation();
  const { enqueueSnackbar } = useSnackbar();
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const isEmpty = !draft.replace(/<[^>]*>/g, '').trim();

  const close = () => {
    setEditing(false);
    setDraft('');
  };

  const handleSubmit = async () => {
    setSubmitting(true);
    try {
      const response = await productApi.appendDescription(productId, draft);
      onUpdated(response.updatedDescription || html);
      close();
      enqueueSnackbar(t('Description updated'), { variant: 'success' });
    } catch (err) {
      enqueueSnackbar(t(err.response?.data?.message || err.message || 'Failed to update description'), {
        variant: 'error',
      });
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Card variant="outlined">
      <CardContent sx={{ p: { xs: 2, md: 3 } }}>
        <Typography variant="h6" component="h2" gutterBottom>
          {t('Product Description')}
        </Typography>
        <Box
          sx={{ overflowWrap: 'anywhere', '& img': { maxWidth: '100%' }, '& ul, & ol': { pl: 3 } }}
          dangerouslySetInnerHTML={{ __html: sanitizeHtml(html) }}
        />
        {isSeller &&
          (editing ? (
            <Box sx={{ mt: 3 }}>
              <Typography
                variant="body2"
                sx={{
                  color: "text.secondary",
                  mb: 1
                }}>
                {t('New text is added below the existing description.')}
              </Typography>
              <RichTextEditor
                value={draft}
                onChange={(event) => setDraft(event.target.value || '')}
                placeholder={t('Add more details about your product...')}
                minHeight={150}
              />
              <Stack direction="row" spacing={1} sx={{ mt: 2 }}>
                <Button variant="contained" onClick={handleSubmit} disabled={submitting || isEmpty}>
                  {submitting ? t('Submitting...') : t('Add to description')}
                </Button>
                <Button onClick={close} disabled={submitting}>
                  {t('Cancel')}
                </Button>
              </Stack>
            </Box>
          ) : (
            <Button variant="outlined" onClick={() => setEditing(true)} sx={{ mt: 2 }}>
              {t('Add More Description')}
            </Button>
          ))}
      </CardContent>
    </Card>
  );
};

export default Description;
