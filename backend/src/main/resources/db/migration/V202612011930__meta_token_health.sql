-- Token health of Meta connections (MSG-04). token_expires_at is when the Instagram long-lived token expires
-- (null for rows connected before this column existed: the refresh job refreshes those first). token_invalid_at is
-- set when Meta rejects a connection's token (Graph 190 or a revoked permission) and cleared by a reconnect.
ALTER TABLE meta_connected_accounts ADD COLUMN token_expires_at TIMESTAMPTZ;
ALTER TABLE meta_connected_accounts ADD COLUMN token_invalid_at TIMESTAMPTZ;
ALTER TABLE meta_connected_pages ADD COLUMN token_invalid_at TIMESTAMPTZ;

-- The refresh job's lookup: valid tokens ordered by expiry.
CREATE INDEX meta_connected_accounts_token_expires_idx ON meta_connected_accounts (token_expires_at)
    WHERE token_invalid_at IS NULL;
