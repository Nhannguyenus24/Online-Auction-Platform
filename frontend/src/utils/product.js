import { normalizeTimestamp } from './formatTime';

const toDate = (value) => (value === null || value === undefined || value === '' ? null : normalizeTimestamp(value));

export const getProductImage = (product) => {
  const primary = product?.images?.find((img) => img.isPrimary) || product?.images?.[0];
  return primary?.url || product?.primaryImageUrl || product?.image || '';
};

/** Listed within the last 30 minutes. */
export const isNewlyListed = (createdAt) => {
  const created = toDate(createdAt);
  return Boolean(created) && Date.now() - created.getTime() <= 30 * 60 * 1000;
};

/** Convert an API product into what the product page needs. */
export const mapProductDetail = (api) => ({
  id: api.id,
  title: api.title,
  description: api.description || '',
  currentPrice: api.currentPrice || 0,
  buyNowPrice: api.buyNowPrice || null,
  startingPrice: api.startingPrice || 0,
  bidIncrement: api.stepPrice || 0,
  nextMinBid: api.nextMinBid || null,
  sellerId: api.sellerId,
  seller: {
    name: api.sellerName || '',
    positiveReviews: api.sellerPositiveReviews ?? api.sellerInfo?.positiveReviews ?? 0,
    negativeReviews: api.sellerNegativeReviews ?? api.sellerInfo?.negativeReviews ?? 0,
    avatar: api.sellerAvatar || '',
  },
  highestBidder: api.highestBidderMasked || '',
  isUserHighestBidder: Boolean(api.isUserHighestBidder),
  isInWatchlist: Boolean(api.isInWatchlist),
  startTime: toDate(api.startsAt),
  endTime: toDate(api.endsAt),
  isAutoExtend: Boolean(api.isAutoExtend),
  status: (api.status || 'active').toLowerCase(),
  category:
    api.categoryId || api.category?.id
      ? { id: api.category?.id || api.categoryId, name: api.category?.name || api.categoryName }
      : null,
  bidCount: api.bidsCount || 0,
  viewCount: api.viewsCount || 0,
  images: (api.images || []).map((img) => img.url).filter(Boolean),
});

export const mapTopBidders = (list) =>
  (list || []).map((bidder) => ({
    id: bidder.bidderId,
    name: bidder.bidderName || 'Anonymous',
    amount: bidder.bidAmount,
    time: toDate(bidder.bidTime),
  }));

export const mapQuestions = (list) =>
  (list || []).map((q) => ({
    id: q.id,
    bidder: {
      name: q.bidderName || q.bidder?.name || 'Anonymous',
      avatar: q.bidderAvatar || q.bidder?.avatar || '',
    },
    question: q.question,
    answer: q.answer,
    askedAt: toDate(q.createdAt || q.askedAt),
    answeredAt: toDate(q.answeredAt),
  }));

/** The server decides the minimum. Listings do not carry it, so work it out for those. */
export const getMinimumBid = (product) =>
  product.nextMinBid || (product.currentPrice || 0) + (product.bidIncrement || 0);

/** Returns a translatable error ({ text, params }) or null when the bid is acceptable. */
export const validateBid = (amount, product) => {
  const minimum = getMinimumBid(product);
  if (!amount || amount < minimum) return { text: 'Bid at least {price}', price: minimum };
  if (product.buyNowPrice && amount > product.buyNowPrice) {
    return { text: 'This is above the Buy Now price ({price}). Use Buy Now instead.', price: product.buyNowPrice };
  }
  return null;
};
