-- MSG-20: replies go through a durable outbound queue. The message row is the idempotency guard (Meta's Send API
-- has no idempotency key): QUEUED (stored, waiting), SENDING (claimed by one consumer), SENT, DELIVERED, READ,
-- FAILED (refused for good) and UNCERTAIN (the request may have reached Meta; never retried automatically, the
-- echo webhook confirms it). UNCERTAIN replaces PENDING, so existing PENDING rows become UNCERTAIN.
ALTER TABLE messages
    DROP CONSTRAINT messages_status_known,
    DROP CONSTRAINT messages_failure_reason_known;

UPDATE messages SET status = 'UNCERTAIN' WHERE status = 'PENDING';

ALTER TABLE messages
    ADD COLUMN attempts INT NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at TIMESTAMPTZ,
    ADD COLUMN last_attempt_at TIMESTAMPTZ,
    ADD CONSTRAINT messages_status_known CHECK (status IN
        ('QUEUED', 'SENDING', 'UNCERTAIN', 'SENT', 'DELIVERED', 'READ', 'FAILED')),
    ADD CONSTRAINT messages_failure_reason_known CHECK (failure_reason IN
        ('WINDOW_CLOSED', 'SEND_FAILED', 'TOKEN_INVALID', 'RETRIES_EXHAUSTED')),
    ADD CONSTRAINT messages_attempts_not_negative CHECK (attempts >= 0),
    ADD CONSTRAINT messages_queued_has_due_time CHECK (status <> 'QUEUED' OR next_attempt_at IS NOT NULL);

DROP INDEX messages_pending_idx;

-- The sweeper reads the QUEUED rows that are due and the SENDING rows that have been held too long; the claim
-- asks whether an earlier reply of the same conversation is still unsent; echo matching looks at a
-- conversation's SENDING and UNCERTAIN rows. All are rare next to the whole table, so partial indexes stay small.
CREATE INDEX messages_queued_due_idx ON messages (next_attempt_at) WHERE status = 'QUEUED';
CREATE INDEX messages_sending_idx ON messages (last_attempt_at) WHERE status = 'SENDING';
CREATE INDEX messages_unsent_conversation_idx ON messages (conversation_id, sent_at)
    WHERE status IN ('QUEUED', 'SENDING');
CREATE INDEX messages_unconfirmed_idx ON messages (conversation_id) WHERE status IN ('SENDING', 'UNCERTAIN');
