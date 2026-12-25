-- Two-step login. In tables of their own, so only the user service can read them.
CREATE TABLE `user_mfa` (
  `user_id`    int PRIMARY KEY,
  `secret`     varchar(255) NOT NULL,           -- encrypted with MFA_ENCRYPTION_KEY
  `enabled_at` datetime     NULL,               -- NULL: set up, but no code entered yet
  `last_step`  bigint       NOT NULL DEFAULT 0, -- 30-second step of the last accepted code: each works once
  FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
);

-- Codes for a lost phone. A used one is deleted.
CREATE TABLE `mfa_recovery_codes` (
  `user_id`   int      NOT NULL,
  `code_hash` char(64) NOT NULL,                -- SHA-256; the codes are random, so a fast hash is enough
  PRIMARY KEY (`user_id`, `code_hash`),
  FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
);

ALTER TABLE `refresh_tokens`
  ADD COLUMN `mfa` boolean NOT NULL DEFAULT FALSE; -- the login of this session needed a code
