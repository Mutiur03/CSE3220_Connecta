-- meta_webhook_events becomes a work queue (MSG-02): intake only stores the event, a scheduled worker claims and
-- processes it. attempts and last_attempt_at are bumped when a worker claims the event, so a failing (poison)
-- event is retried after a back-off and gives up after a limit. failed_at marks an event the worker gave up on;
-- it is never claimed again.
ALTER TABLE meta_webhook_events
    ADD COLUMN attempts        INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN last_attempt_at TIMESTAMPTZ,
    ADD COLUMN failed_at       TIMESTAMPTZ,
    ADD CONSTRAINT meta_webhook_events_attempts_not_negative CHECK (attempts >= 0);

-- The worker's claim: events neither processed nor failed, oldest first.
DROP INDEX meta_webhook_events_pending_idx;
CREATE INDEX meta_webhook_events_pending_idx ON meta_webhook_events (received_at)
    WHERE processed_at IS NULL AND failed_at IS NULL;
