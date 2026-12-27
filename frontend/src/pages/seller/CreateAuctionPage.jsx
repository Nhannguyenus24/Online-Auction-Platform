import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Controller, useForm, useWatch } from 'react-hook-form';
import { yupResolver } from '@hookform/resolvers/yup';
import { useSnackbar } from 'notistack';
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Container,
  FormControlLabel,
  Grid,
  Stack,
  Step,
  StepLabel,
  Stepper,
  Switch,
  TextField,
  Typography,
} from '@mui/material';
import CategorySelector from '../../components/CategorySelector';
import ImageUpload from '../../components/ImageUpload';
import MoneyField from '../../components/MoneyField';
import Page from '../../components/Page';
import RichTextEditor from '../../components/RichTextEditor';
import ImageGallery from '../../components/product/ImageGallery';
import { useAuth } from '../../hooks/useAuth';
import { useTranslation } from '../../i18n/useTranslation';
import { sellerApi } from '../../services/sellerApi';
import {
  STEPS,
  auctionSchema,
  clearDraft,
  getDefaultValues,
  getPlainText,
  loadDraft,
  saveDraft,
} from '../../utils/auctionForm';
import { formatPrice } from '../../utils/formatNumber';
import { fVNDateTime } from '../../utils/formatTime';

const AUTO_EXTEND_SECONDS = 600;

const Review = ({ values }) => {
  const { t } = useTranslation();
  const rows = [
    ['Starting Price', formatPrice(Number(values.startingPrice))],
    ['Bid Increment', formatPrice(Number(values.bidIncrement))],
    ['Buy Now Price', values.buyNowPrice ? formatPrice(Number(values.buyNowPrice)) : t('None')],
    ['Starts', fVNDateTime(new Date(values.startsAt))],
    ['Ends', fVNDateTime(new Date(values.endsAt))],
    ['Auto-Extend Auction', t(values.autoExtend ? 'On' : 'Off')],
  ];

  return (
    <Grid container spacing={3}>
      <Grid size={{ xs: 12, md: 6 }}>
        <ImageGallery images={values.images.map((image) => image.preview)} title={values.title} />
      </Grid>
      <Grid size={{ xs: 12, md: 6 }}>
        <Typography
          variant="h5"
          component="h2"
          gutterBottom
          sx={{
            fontWeight: "bold",
            overflowWrap: 'anywhere'
          }}>
          {values.title}
        </Typography>
        <Stack component="dl" spacing={1} sx={{ my: 2 }}>
          {rows.map(([label, value]) => (
            <Stack key={label} direction="row" spacing={2} sx={{
              justifyContent: "space-between"
            }}>
              <Typography component="dt" sx={{
                color: "text.secondary"
              }}>
                {t(label)}
              </Typography>
              <Typography
                component="dd"
                sx={{
                  fontWeight: 600,
                  m: 0
                }}>
                {value}
              </Typography>
            </Stack>
          ))}
        </Stack>
        <Typography variant="body2" sx={{ overflowWrap: 'anywhere', maxHeight: 200, overflow: 'auto' }}>
          {getPlainText(values.description)}
        </Typography>
      </Grid>
    </Grid>
  );
};

const SellerCreateAuctionPage = () => {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const { enqueueSnackbar } = useSnackbar();
  const { user } = useAuth();
  const userId = user?.id;
  const [draft] = useState(() => loadDraft(userId));
  const [showDraftNotice, setShowDraftNotice] = useState(Boolean(draft));
  const [step, setStep] = useState(0);

  const {
    control,
    register,
    handleSubmit,
    reset,
    setValue,
    trigger,
    formState: { errors, isSubmitting },
  } = useForm({
    resolver: yupResolver(auctionSchema),
    defaultValues: draft || getDefaultValues(),
    mode: 'onTouched',
  });
  const values = useWatch({ control });

  // Save shortly after typing stops, but never after the auction was created
  const submitted = useRef(false);
  useEffect(() => {
    const timer = setTimeout(() => {
      if (!submitted.current) saveDraft(userId, values);
    }, 500);
    return () => clearTimeout(timer);
  }, [userId, values]);

  const goTo = (next) => {
    setStep(next);
    window.scrollTo({ top: 0 });
  };

  const handleNext = async () => {
    if (await trigger(STEPS[step].fields, { shouldFocus: true })) goTo(step + 1);
  };

  const handleDiscardDraft = () => {
    clearDraft(userId);
    reset(getDefaultValues());
    setShowDraftNotice(false);
    goTo(0);
  };

  const onSubmit = async (data) => {
    try {
      const response = await sellerApi.createAuctionListing({
        title: data.title,
        description: data.description,
        categoryId: data.childCategory,
        startingPrice: data.startingPrice,
        stepPrice: data.bidIncrement,
        startsAt: `${data.startsAt}:00`,
        endsAt: `${data.endsAt}:00`,
        buyNowPrice: data.buyNowPrice || null,
        isAutoExtend: data.autoExtend,
        autoExtendSeconds: data.autoExtend ? AUTO_EXTEND_SECONDS : null,
        images: data.images.map((image) => image.file),
      });
      if (!response.success) throw new Error(response.message);
      submitted.current = true;
      clearDraft(userId);
      enqueueSnackbar(t('Your auction was created'), { variant: 'success' });
      navigate('/seller/products');
    } catch (error) {
      enqueueSnackbar(
        t(error.response?.data?.message || error.message || 'Create auction listing failed. Please try again.'),
        { variant: 'error' }
      );
    }
  };

  // For example, the start time passed while the seller was reviewing
  const onInvalid = (invalid) => {
    const target = STEPS.findIndex(({ fields }) => fields.some((field) => invalid[field]));
    if (target >= 0) goTo(target);
    enqueueSnackbar(t('Please check the highlighted fields'), { variant: 'warning' });
  };

  const isLast = step === STEPS.length - 1;

  const moneyField = (name, label, hint, required = true) => (
    <Controller
      name={name}
      control={control}
      render={({ field }) => (
        <MoneyField
          fullWidth
          required={required}
          label={t(label)}
          name={field.name}
          inputRef={field.ref}
          value={field.value}
          onChange={field.onChange}
          onBlur={field.onBlur}
          error={Boolean(errors[name])}
          helperText={t(errors[name]?.message || hint)}
        />
      )}
    />
  );

  return (
    <Page title={t('Create Auction')}>
      <Container maxWidth="md" sx={{ py: { xs: 2, md: 4 } }}>
        <Typography
          variant="h4"
          component="h1"
          sx={{
            fontWeight: 700,
            mb: 3
          }}>
          {t('Create New Auction')}
        </Typography>

        <Stepper activeStep={step} alternativeLabel sx={{ mb: 3 }}>
          {STEPS.map(({ label }) => (
            <Step key={label}>
              <StepLabel>{t(label)}</StepLabel>
            </Step>
          ))}
        </Stepper>

        {showDraftNotice && (
          <Alert
            severity="info"
            sx={{ mb: 2 }}
            onClose={() => setShowDraftNotice(false)}
          >
            {t('We restored your unfinished draft. Photos need to be added again.')}{' '}
            <Button size="small" onClick={handleDiscardDraft}>
              {t('Start over')}
            </Button>
          </Alert>
        )}

        <Card variant="outlined">
          <CardContent
            component="form"
            noValidate
            onSubmit={(event) => {
              event.preventDefault();
              if (isLast) handleSubmit(onSubmit, onInvalid)(event);
              else handleNext();
            }}
            sx={{ p: { xs: 2, md: 4 } }}
          >
            {step === 0 && (
              <Stack spacing={3}>
                <TextField
                  fullWidth
                  required
                  label={t('Product Title')}
                  placeholder={t('e.g., Luxury Swiss Automatic Watch - Rose Gold')}
                  {...register('title')}
                  error={Boolean(errors.title)}
                  helperText={t(errors.title?.message)}
                />
                <CategorySelector
                  parentCategory={values.parentCategory}
                  childCategory={values.childCategory}
                  onChange={({ target }) => {
                    const isSet = Boolean(target.value);
                    setValue(target.name, target.value, { shouldValidate: isSet });
                    if (target.name === 'parentCategory') setValue('childCategory', '');
                  }}
                  error={errors.parentCategory?.message || errors.childCategory?.message}
                />
                <Box>
                  <Typography variant="subtitle1" component="h2" gutterBottom sx={{
                    fontWeight: 600
                  }}>
                    {t('Product Description')}
                  </Typography>
                  <Controller
                    name="description"
                    control={control}
                    render={({ field }) => (
                      <RichTextEditor
                        value={field.value}
                        onChange={(event) => field.onChange(event.target.value || '')}
                        onBlur={field.onBlur}
                        error={Boolean(errors.description)}
                        helperText={t(errors.description?.message || 'At least 20 characters')}
                        placeholder={t('Describe the condition, size, age and anything a buyer should know')}
                        minHeight={220}
                      />
                    )}
                  />
                </Box>
              </Stack>
            )}

            {step === 1 && (
              <Controller
                name="images"
                control={control}
                render={({ field }) => (
                  <ImageUpload
                    images={field.value}
                    onChange={(images) => setValue('images', images, { shouldValidate: Boolean(errors.images) })}
                    error={errors.images?.message}
                  />
                )}
              />
            )}

            {step === 2 && (
              <Grid container spacing={3}>
                <Grid size={{ xs: 12, md: 4 }}>
                  {moneyField('startingPrice', 'Starting Price', 'The first bid starts from here')}
                </Grid>
                <Grid size={{ xs: 12, md: 4 }}>
                  {moneyField('bidIncrement', 'Bid Increment', 'Minimum increase per bid')}
                </Grid>
                <Grid size={{ xs: 12, md: 4 }}>
                  {moneyField('buyNowPrice', 'Buy Now Price', 'Optional - allows instant purchase', false)}
                </Grid>
                <Grid size={{ xs: 12, md: 6 }}>
                  <TextField
                    fullWidth
                    required
                    type="datetime-local"
                    label={t('Start Date & Time')}
                    {...register('startsAt')}
                    error={Boolean(errors.startsAt)}
                    helperText={t(errors.startsAt?.message || 'When the auction will start accepting bids')}
                    slotProps={{ inputLabel: { shrink: true } }}
                  />
                </Grid>
                <Grid size={{ xs: 12, md: 6 }}>
                  <TextField
                    fullWidth
                    required
                    type="datetime-local"
                    label={t('End Date & Time')}
                    {...register('endsAt')}
                    error={Boolean(errors.endsAt)}
                    helperText={t(errors.endsAt?.message || 'When the auction will end')}
                    slotProps={{ inputLabel: { shrink: true } }}
                  />
                </Grid>
                <Grid size={12}>
                  <Controller
                    name="autoExtend"
                    control={control}
                    render={({ field }) => (
                      <FormControlLabel
                        control={<Switch checked={field.value} onChange={field.onChange} />}
                        label={
                          <Box>
                            <Typography sx={{
                              fontWeight: 500
                            }}>{t('Auto-Extend Auction')}</Typography>
                            <Typography variant="body2" sx={{
                              color: "text.secondary"
                            }}>
                              {t('A bid in the last 10 minutes resets the time left to 10 minutes, so nobody wins at the last second.')}
                            </Typography>
                          </Box>
                        }
                      />
                    )}
                  />
                </Grid>
              </Grid>
            )}

            {isLast && <Review values={values} />}

            <Stack
              direction="row"
              sx={{
                justifyContent: "space-between",
                mt: 4
              }}>
              <Button
                type="button"
                onClick={() => (step === 0 ? navigate('/seller/home') : goTo(step - 1))}
                disabled={isSubmitting}
              >
                {t(step === 0 ? 'Cancel' : 'Back')}
              </Button>
              <Button type="submit" variant="contained" size="large" disabled={isSubmitting}>
                {isSubmitting ? t('Creating...') : t(isLast ? 'Create Auction' : 'Next')}
              </Button>
            </Stack>
          </CardContent>
        </Card>
      </Container>
    </Page>
  );
};

export default SellerCreateAuctionPage;
