-- MSG-07: the delivery state of an outbound message. A reply Meta accepted is SENT, delivery and read receipts
-- move it to DELIVERED and READ (never backwards), a send Meta refused is FAILED with a reason, and a send whose
-- outcome is unknown is PENDING until the webhook echo or the sync confirms it. Inbound messages stay SENT.
-- Existing rows are all messages Meta accepted, so SENT is the correct default for them.
ALTER TABLE messages
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'SENT',
    ADD COLUMN failure_reason VARCHAR(32),
    ADD CONSTRAINT messages_status_known CHECK (status IN ('PENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED')),
    ADD CONSTRAINT messages_failure_reason_known CHECK (failure_reason IN ('WINDOW_CLOSED', 'SEND_FAILED')),
    ADD CONSTRAINT messages_failure_reason_only_when_failed CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL)),
    ADD CONSTRAINT messages_status_inbound_sent CHECK (direction = 'OUTBOUND' OR status = 'SENT');

-- Receipts update a conversation's outbound rows up to a watermark; messages_conversation_sent_idx
-- (conversation_id, sent_at) already serves that query. Echo matching looks up a conversation's PENDING rows,
-- which are rare, so a partial index keeps it cheap.
CREATE INDEX messages_pending_idx ON messages (conversation_id) WHERE status = 'PENDING';
