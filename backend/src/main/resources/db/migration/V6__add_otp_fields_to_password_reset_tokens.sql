-- Migration V6: Add attempt_count and adjust token constraints for hashed 6-digit OTPs
ALTER TABLE password_reset_tokens ADD COLUMN IF NOT EXISTS attempt_count INT DEFAULT 0 NOT NULL;
ALTER TABLE password_reset_tokens DROP CONSTRAINT IF EXISTS password_reset_tokens_token_key;
