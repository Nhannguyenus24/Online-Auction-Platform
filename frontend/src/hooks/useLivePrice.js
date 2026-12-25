import { useEffect, useRef } from 'react';

const API = import.meta.env.VITE_API_URL || 'http://localhost:8080';

/**
 * Calls onChange with { currentPrice, nextMinBid, bidsCount, endsAt, status } on
 * every change of a product's price, and onReconnect when changes may have been
 * missed. The browser reconnects by itself, except after an error status.
 */
export default function useLivePrice(productId, { onChange, onReconnect }) {
  const handlers = useRef({});
  useEffect(() => {
    handlers.current = { onChange, onReconnect };
  });

  useEffect(() => {
    if (!productId) return undefined;

    const source = new EventSource(`${API}/api/guest/products/${productId}/live`);
    let interrupted = false;
    source.addEventListener('price', (event) => handlers.current.onChange(JSON.parse(event.data)));
    source.onerror = () => {
      interrupted = true;
    };
    source.onopen = () => {
      if (interrupted) handlers.current.onReconnect();
      interrupted = false;
    };
    // Without a connection, ask from time to time instead
    const fallback = setInterval(() => {
      if (source.readyState !== EventSource.OPEN) handlers.current.onReconnect();
    }, 30_000);

    return () => {
      clearInterval(fallback);
      source.close();
    };
  }, [productId]);
}
