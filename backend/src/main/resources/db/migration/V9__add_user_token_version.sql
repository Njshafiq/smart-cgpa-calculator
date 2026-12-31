-- Session-token version for invalidating JWTs after a password reset.
-- Default 0 matches legacy tokens that carry no "tv" claim (treated as
-- version 0), so existing sessions keep working until a password reset
-- increments the version and old tokens are rejected.
ALTER TABLE users ADD COLUMN IF NOT EXISTS token_version INTEGER NOT NULL DEFAULT 0;
