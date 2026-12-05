package com.connecta.backend.realtime.dto;

import com.connecta.backend.inbox.dto.MessageResponse;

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
