-- Each bidder's current maximum. Replaces the Redis sorted set auction:{id}:bids.
CREATE TABLE `proxy_bids` (
  `product_id`    int           NOT NULL,
  `bidder_id`     int           NOT NULL,
  `max_amount`    decimal(18,2) NOT NULL,
  `placed_bid_id` int           NOT NULL, -- the bid that set this maximum; the lower id wins a tie
  PRIMARY KEY (`product_id`, `bidder_id`),
  KEY `idx_proxy_bids_rank` (`product_id`, `max_amount` DESC, `placed_bid_id`),
  FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
  FOREIGN KEY (`bidder_id`) REFERENCES `users` (`id`)
);

-- bids is append-only: amount is the bidder's private maximum, price_after the public price
ALTER TABLE `bids`
  ADD COLUMN `price_after` decimal(18,2) NULL,
  ADD COLUMN `idempotency_key` char(36) NULL,
  ADD UNIQUE KEY `uq_bids_request` (`bidder_id`, `idempotency_key`);

ALTER TABLE `products`
  ADD COLUMN `highest_bidder_id` int NULL,
  ADD KEY `idx_products_due` (`status`, `ends_at`),
  ADD FOREIGN KEY (`highest_bidder_id`) REFERENCES `users` (`id`);

-- Events written in the same transaction as the change they describe
CREATE TABLE `outbox_events` (
  `id`           bigint PRIMARY KEY AUTO_INCREMENT,
  `event_id`     char(36)     NOT NULL UNIQUE,
  `routing_key`  varchar(100) NOT NULL,
  `payload`      longtext     NOT NULL,
  `created_at`   timestamp(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `published_at` timestamp(3) NULL,
  KEY `idx_outbox_unpublished` (`published_at`, `id`)
);

-- Events a consumer has already handled; the outbox may deliver one twice
CREATE TABLE `processed_events` (
  `event_id`     char(36) PRIMARY KEY,
  `processed_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY `idx_processed_events_time` (`processed_at`)
);

-- Backfill: until now a bidder's maximum was their latest bid, unless they were banned
INSERT INTO `proxy_bids` (`product_id`, `bidder_id`, `max_amount`, `placed_bid_id`)
SELECT b.`product_id`, b.`bidder_id`, b.`amount`, b.`id`
FROM `bids` b
JOIN (SELECT MAX(`id`) AS `id` FROM `bids` GROUP BY `product_id`, `bidder_id`) latest ON latest.`id` = b.`id`
WHERE NOT EXISTS (SELECT 1 FROM `product_bans` pb
                  WHERE pb.`product_id` = b.`product_id` AND pb.`user_id` = b.`bidder_id`);

UPDATE `products` p
SET p.`highest_bidder_id` = (SELECT pb.`bidder_id` FROM `proxy_bids` pb
                             WHERE pb.`product_id` = p.`id`
                             ORDER BY pb.`max_amount` DESC, pb.`placed_bid_id` LIMIT 1),
    p.`updated_at` = p.`updated_at`;
