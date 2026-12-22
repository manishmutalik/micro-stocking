-- Shopify now refuses non-expiring offline tokens for new apps: the access token lasts about an hour and is
-- renewed with a refresh token (rotated on every renewal). Both are encrypted like the access token.
ALTER TABLE shopify_shops
    ADD COLUMN token_expires_at      timestamptz,
    ADD COLUMN refresh_ciphertext    bytea,
    ADD COLUMN refresh_iv            bytea,
    ADD COLUMN refresh_key_version   text,
    ADD COLUMN refresh_expires_at    timestamptz;
