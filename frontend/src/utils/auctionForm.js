import * as yup from 'yup';

export const MIN_IMAGES = 3;
export const MAX_IMAGE_BYTES = 5 * 1024 * 1024;

const IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/gif'];

export const getPlainText = (html) =>
  new DOMParser().parseFromString(html || '', 'text/html').body.textContent.trim();

const price = (label) =>
  yup
    .number()
    .typeError(`${label} is required`)
    .required(`${label} is required`)
    .min(1000, `${label} must be at least 1,000 VND`);

export const auctionSchema = yup.object({
  title: yup
    .string()
    .trim()
    .required('Product title is required')
    .min(5, 'Title must be at least 5 characters'),
  parentCategory: yup.string().required('Parent category is required'),
  childCategory: yup.string().required('Subcategory is required'),
  description: yup
    .string()
    .test('min-length', 'Description must be at least 20 characters', (value) => getPlainText(value).length >= 20),
  images: yup.array().min(MIN_IMAGES, 'Please upload at least 3 images'),
  startingPrice: price('Starting price'),
  bidIncrement: price('Bid increment'),
  buyNowPrice: yup
    .number()
    .nullable()
    .transform((value, original) => (original === '' || Number.isNaN(value) ? null : value))
    .test(
      'above-start',
      'Buy Now price must be higher than the starting price',
      (value, { parent }) => !value || value > (Number(parent.startingPrice) || 0)
    ),
  startsAt: yup
    .string()
    .required('Start date and time is required')
    .test('future', 'Start date must be in the future', (value) => new Date(value) > new Date()),
  endsAt: yup
    .string()
    .required('End date and time is required')
    .test(
      'after-start',
      'End date must be after start date',
      (value, { parent }) => new Date(value) > new Date(parent.startsAt)
    ),
  autoExtend: yup.boolean(),
});

/** Each step lists the fields that must be valid before moving on. */
export const STEPS = [
  { label: 'Product details', fields: ['title', 'parentCategory', 'childCategory', 'description'] },
  { label: 'Photos', fields: ['images'] },
  { label: 'Price and schedule', fields: ['startingPrice', 'bidIncrement', 'buyNowPrice', 'startsAt', 'endsAt'] },
  { label: 'Review', fields: [] },
];

const pad = (num) => String(num).padStart(2, '0');

/** Value for <input type="datetime-local">, in the seller's own time zone. */
const toLocalInput = (date) =>
  `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;

export const getDefaultValues = () => {
  const start = new Date(Date.now() + 60 * 60 * 1000);
  const end = new Date(start.getTime() + 7 * 24 * 60 * 60 * 1000);
  return {
    title: '',
    parentCategory: '',
    childCategory: '',
    description: '',
    images: [],
    startingPrice: '',
    bidIncrement: '',
    buyNowPrice: '',
    startsAt: toLocalInput(start),
    endsAt: toLocalInput(end),
    autoExtend: false,
  };
};

/** Split chosen files into usable ones and ones to report back. */
export const splitImageFiles = (files) => {
  const accepted = [];
  const rejected = [];
  files.forEach((file) => {
    (IMAGE_TYPES.includes(file.type) && file.size <= MAX_IMAGE_BYTES ? accepted : rejected).push(file);
  });
  return { accepted, rejected };
};

// ---- Draft (text only; browsers cannot store the chosen files) ----

const draftKey = (userId) => `auction-draft:${userId}`;

export const loadDraft = (userId) => {
  try {
    const draft = JSON.parse(localStorage.getItem(draftKey(userId)));
    if (!draft) return null;
    const values = { ...getDefaultValues(), ...draft, images: [] };
    if (new Date(values.startsAt) <= new Date()) {
      const { startsAt, endsAt } = getDefaultValues();
      Object.assign(values, { startsAt, endsAt });
    }
    return values;
  } catch {
    return null;
  }
};

export const saveDraft = (userId, values) => {
  const { title, parentCategory, childCategory, description, startingPrice, bidIncrement, buyNowPrice } = values;
  const { startsAt, endsAt, autoExtend } = values;
  const hasContent = title || parentCategory || getPlainText(description) || startingPrice || bidIncrement || buyNowPrice;
  try {
    if (!hasContent) {
      localStorage.removeItem(draftKey(userId));
      return;
    }
    localStorage.setItem(
      draftKey(userId),
      JSON.stringify({
        title,
        parentCategory,
        childCategory,
        description,
        startingPrice,
        bidIncrement,
        buyNowPrice,
        startsAt,
        endsAt,
        autoExtend,
      })
    );
  } catch {
    // A full or blocked storage only means the draft is not kept.
  }
};

export const clearDraft = (userId) => {
  try {
    localStorage.removeItem(draftKey(userId));
  } catch {
    // Nothing to clear when storage is blocked.
  }
};
