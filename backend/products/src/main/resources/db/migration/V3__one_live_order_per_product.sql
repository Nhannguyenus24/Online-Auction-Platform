-- A product can be sold once. Cancelled orders do not count, so it can be sold again.
-- If this fails, two live orders exist for one product. Find them, cancel the wrong one, then retry:
--   SELECT product_id, COUNT(*) FROM orders WHERE status <> 'cancelled' GROUP BY product_id HAVING COUNT(*) > 1;
CREATE UNIQUE INDEX `uq_orders_live_product`
  ON `orders` ((CASE WHEN `status` = 'cancelled' THEN NULL ELSE `product_id` END));

-- An auction that has a live order is sold. Left active, closing it would fail on the index above forever.
UPDATE `products` p
SET p.`status` = 'ended', p.`updated_at` = p.`updated_at`
WHERE p.`status` = 'active'
  AND EXISTS (SELECT 1 FROM `orders` o WHERE o.`product_id` = p.`id` AND o.`status` <> 'cancelled');
