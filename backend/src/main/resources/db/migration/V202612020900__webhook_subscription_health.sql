-- Webhook subscription health of Meta connections (MSG-09). Set when the app could not subscribe the Page or
-- Instagram account to message webhooks (at connect or in the scheduled check), cleared once it is subscribed.
-- While it is set no live messages arrive, so the admin sees it on the connection.
ALTER TABLE meta_connected_accounts ADD COLUMN webhook_subscription_failed_at TIMESTAMPTZ;
ALTER TABLE meta_connected_pages ADD COLUMN webhook_subscription_failed_at TIMESTAMPTZ;
