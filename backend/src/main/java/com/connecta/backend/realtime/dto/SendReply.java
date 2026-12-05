package com.connecta.backend.realtime.dto;

import com.connecta.backend.inbox.dto.MessageResponse;

/**
 * The answer to one {@code send} frame, pushed to the session that sent it only. {@code send.ack} carries the stored
 * reply (QUEUED, or the earlier one when the same {@code clientMessageId} was sent before). {@code send.error}
 * carries a {@code code}; {@code retryable} says whether sending the same frame again can work, and
 * {@code retryAfterSeconds} is set for RATE_LIMITED. Never a stack trace, class name or provider message.
 */
public record SendReply(
        String type,
        String clientMessageId,
        MessageResponse message,
        String code,
        Boolean retryable,
        Long retryAfterSeconds,
        String detail) {

    public static final String ACK = "send.ack";
    public static final String ERROR = "send.error";

    public static SendReply ack(String clientMessageId, MessageResponse message) {
        return new SendReply(ACK, clientMessageId, message, null, null, null, null);
    }

    public static SendReply error(String clientMessageId, RealtimeErrorCode code, Long retryAfterSeconds, String detail) {
        return new SendReply(ERROR, clientMessageId, null, code.name(), code.retryable(), retryAfterSeconds, detail);
    }
}
