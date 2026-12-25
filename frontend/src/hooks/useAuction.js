import { useCallback, useEffect, useRef, useState } from 'react';
import { productApi } from '../services/productApi';
import { mapProductDetail, mapTopBidders } from '../utils/product';

const POLL_MS = 5000;

// With maximum bids the price can move while the leader stays the same, so watch every bidder.
const biddersKey = (bidders) => bidders.map((bidder) => `${bidder.id}:${bidder.amount}`).join('|');

/**
 * Loads a product and keeps its price, bids and end time fresh while it is live.
 * `preview` is the listing data a visitor clicked on. Bids need a signed-in user.
 */
export const useAuction = ({ productId, isReady, isAuthenticated, preview }) => {
  const [product, setProduct] = useState(null);
  const [bidders, setBidders] = useState([]);
  const [status, setStatus] = useState('loading'); // loading | ready | needs-login | error
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const lastBidders = useRef('');

  const refreshProduct = useCallback(async () => {
    const response = await productApi.getProductById(productId);
    setProduct(mapProductDetail(response.product));
  }, [productId]);

  const refreshBidders = useCallback(async () => {
    const response = await productApi.getTopBidders(productId, 5);
    const next = mapTopBidders(response.topBidders);
    setBidders(next);
    const changed = biddersKey(next) !== lastBidders.current;
    lastBidders.current = biddersKey(next);
    return changed;
  }, [productId]);

  const refresh = useCallback(
    () => Promise.allSettled([refreshProduct(), refreshBidders()]),
    [refreshProduct, refreshBidders]
  );

  useEffect(() => {
    if (!isReady) return undefined;
    let cancelled = false;

    const load = async () => {
      setStatus('loading');
      setBidders([]);
      lastBidders.current = '';
      try {
        const response = await productApi.getProductById(productId);
        if (cancelled) return;
        setProduct(mapProductDetail(response.product));
        setStatus('ready');
      } catch (err) {
        if (cancelled) return;
        if (isAuthenticated) {
          setError(err.response?.data?.message || err.message || 'Failed to load product');
          setStatus('error');
        } else if (preview) {
          setProduct(mapProductDetail(preview));
          setStatus('ready');
        } else {
          setStatus('needs-login');
        }
        return;
      }
      if (isAuthenticated) {
        // The product is still useful when the bid list fails; polling tries again.
        await refreshBidders().catch(() => {});
      }
    };

    load();
    return () => {
      cancelled = true;
    };
  }, [productId, isReady, isAuthenticated, preview, attempt, refreshBidders]);

  // Poll the bid list only. Loading the product counts as a view on the server,
  // so it is fetched again only when the bids have actually changed.
  const isLive = status === 'ready' && isAuthenticated && product?.status === 'active';
  useEffect(() => {
    if (!isLive) return undefined;
    let busy = false;
    const timer = setInterval(async () => {
      if (busy || document.hidden) return;
      busy = true;
      try {
        if (await refreshBidders()) await refreshProduct();
      } catch {
        // Keep showing the last known state; the next tick tries again.
      } finally {
        busy = false;
      }
    }, POLL_MS);
    return () => clearInterval(timer);
  }, [isLive, refreshBidders, refreshProduct]);

  return {
    product,
    bidders,
    status,
    error,
    refresh,
    setProduct,
    retry: () => setAttempt((n) => n + 1),
  };
};
