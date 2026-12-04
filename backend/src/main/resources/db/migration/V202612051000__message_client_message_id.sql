-- Idempotent reply sends: the browser names each reply it submits (a UUID). A retry of the same send, after a
-- lost answer or a reconnect, finds the stored row instead of queueing a second reply. Nullable: replies that
-- come from Meta (inbound, echoes, imports) and older rows have none. Unique per organization, never across them.
ALTER TABLE messages ADD COLUMN client_message_id VARCHAR(64);

CREATE UNIQUE INDEX messages_client_message_id_uidx ON messages (organization_id, client_message_id)
    WHERE client_message_id IS NOT NULL;
