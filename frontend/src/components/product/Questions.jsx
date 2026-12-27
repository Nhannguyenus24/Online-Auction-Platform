import { useCallback, useEffect, useState } from 'react';
import { Avatar, Box, Button, Paper, Skeleton, Stack, TextField, Typography } from '@mui/material';
import { Send } from '@mui/icons-material';
import { useSnackbar } from 'notistack';
import EmptyState from '../EmptyState';
import ErrorState from '../ErrorState';
import { useTranslation } from '../../i18n/useTranslation';
import { productApi } from '../../services/productApi';
import { fVNDateTime } from '../../utils/formatTime';
import { mapQuestions } from '../../utils/product';

/** Text box with its own draft and submit state, used for questions and answers. */
const ReplyForm = ({ label, buttonLabel, rows, onSubmit }) => {
  const { t } = useTranslation();
  const { enqueueSnackbar } = useSnackbar();
  const [text, setText] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event) => {
    event.preventDefault();
    if (!text.trim() || submitting) return;
    setSubmitting(true);
    try {
      await onSubmit(text.trim());
      setText('');
    } catch (err) {
      enqueueSnackbar(t(err.response?.data?.message || err.message || 'Failed to send'), {
        variant: 'error',
      });
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Box component="form" onSubmit={handleSubmit}>
      <TextField
        fullWidth
        multiline
        rows={rows}
        label={label}
        value={text}
        onChange={(event) => setText(event.target.value)}
        sx={{ mb: 1.5 }}
      />
      <Button type="submit" variant="contained" startIcon={<Send />} disabled={!text.trim() || submitting}>
        {submitting ? t('Submitting...') : buttonLabel}
      </Button>
    </Box>
  );
};

const Questions = ({ productId, isSeller }) => {
  const { t } = useTranslation();
  const { enqueueSnackbar } = useSnackbar();
  const [state, setState] = useState({ loading: true, items: [], error: '' });

  const load = useCallback(
    () =>
      productApi
        .getQuestions(productId)
        .then((response) => setState({ loading: false, items: mapQuestions(response.questions), error: '' }))
        .catch(() => setState({ loading: false, items: [], error: 'Failed to load questions' })),
    [productId]
  );

  useEffect(() => {
    load();
  }, [load]);

  const handleAsk = async (text) => {
    await productApi.askQuestion(productId, text);
    enqueueSnackbar(t('Question sent to the seller'), { variant: 'success' });
    await load();
  };

  const handleAnswer = async (questionId, text) => {
    await productApi.answerQuestion(productId, questionId, text);
    enqueueSnackbar(t('Answer posted'), { variant: 'success' });
    await load();
  };

  return (
    <Stack spacing={3}>
      {!isSeller && (
        <ReplyForm label={t('Ask the seller a question')} buttonLabel={t('Submit Question')} rows={3} onSubmit={handleAsk} />
      )}

      {state.loading ? (
        <Box>
          <Skeleton height={60} />
          <Skeleton height={60} />
        </Box>
      ) : state.error ? (
        <ErrorState message={state.error} onRetry={load} />
      ) : state.items.length === 0 ? (
        <EmptyState title={t('No questions yet')} />
      ) : (
        state.items.map((item) => (
          <Paper key={item.id} variant="outlined" sx={{ p: 2 }}>
            <Stack direction="row" spacing={2}>
              <Avatar src={item.bidder.avatar} alt="" />
              <Box sx={{ flex: 1, minWidth: 0 }}>
                <Stack
                  direction="row"
                  useFlexGap
                  spacing={1}
                  sx={{
                    justifyContent: "space-between",
                    flexWrap: "wrap"
                  }}>
                  <Typography sx={{
                    fontWeight: 600
                  }}>{item.bidder.name}</Typography>
                  <Typography variant="caption" sx={{
                    color: "text.secondary"
                  }}>
                    {item.askedAt ? fVNDateTime(item.askedAt) : ''}
                  </Typography>
                </Stack>
                <Typography sx={{ mt: 0.5, overflowWrap: 'anywhere' }}>{item.question}</Typography>
                {item.answer ? (
                  <Box sx={{ mt: 1.5, p: 1.5, bgcolor: 'primary.lighter', borderRadius: 1 }}>
                    <Typography variant="body2" sx={{
                      fontWeight: 600
                    }}>
                      {t("Seller's answer")}
                      {item.answeredAt ? ` · ${fVNDateTime(item.answeredAt)}` : ''}
                    </Typography>
                    <Typography variant="body2" sx={{ overflowWrap: 'anywhere' }}>
                      {item.answer}
                    </Typography>
                  </Box>
                ) : isSeller ? (
                  <Box sx={{ mt: 2 }}>
                    <ReplyForm
                      label={t('Your answer')}
                      buttonLabel={t('Submit Answer')}
                      rows={2}
                      onSubmit={(text) => handleAnswer(item.id, text)}
                    />
                  </Box>
                ) : (
                  <Typography
                    variant="body2"
                    sx={{
                      color: "text.secondary",
                      mt: 1
                    }}>
                    {t('Waiting for the seller to answer')}
                  </Typography>
                )}
              </Box>
            </Stack>
          </Paper>
        ))
      )}
    </Stack>
  );
};

export default Questions;
