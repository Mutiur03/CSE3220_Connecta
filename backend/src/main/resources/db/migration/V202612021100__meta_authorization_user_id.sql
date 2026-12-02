-- MSG-12: Meta's deauthorize and data-deletion callbacks name only the Meta user (app-scoped id). meta_user_id is
-- the Facebook user who granted the organization's access, read from /me when the grant is stored, so a callback
-- can find that user's grants. Null for grants stored before this column existed (they are found after a reconnect).
ALTER TABLE meta_authorizations ADD COLUMN meta_user_id VARCHAR(64);
CREATE INDEX meta_authorizations_meta_user_idx ON meta_authorizations (meta_user_id);

-- Instagram callbacks name the Instagram account, which is looked up across organizations.
CREATE INDEX meta_connected_accounts_external_idx ON meta_connected_accounts (platform, external_account_id);
