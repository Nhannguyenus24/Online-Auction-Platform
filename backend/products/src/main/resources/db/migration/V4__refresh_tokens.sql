-- Refresh tokens that may still be used, one row per token issued. The token itself is not stored, only its id.
CREATE TABLE `refresh_tokens` (
  `id`         char(36) PRIMARY KEY,          -- the token's jti
  `family_id`  char(36) NOT NULL,             -- all tokens that descend from one login
  `user_id`    int      NOT NULL,
  `expires_at` datetime NOT NULL,
  `used_at`    datetime NULL,                 -- exchanged for a new token
  `revoked_at` datetime NULL,                 -- logout, password change, or a stolen token
  KEY `idx_refresh_tokens_family` (`family_id`),
  KEY `idx_refresh_tokens_expiry` (`expires_at`),
  FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
);
