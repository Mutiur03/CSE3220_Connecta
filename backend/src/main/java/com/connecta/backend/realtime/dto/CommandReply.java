package com.connecta.backend.realtime.dto;

/**
 * The answer to one {@code command} frame, sent to the session that asked only. {@code command.result} carries the
 * command's {@code result} (null when it has none); {@code command.error} carries a {@code code} and a short, safe
 * {@code detail}. {@code id} echoes the request id so the client can match it.
 */
public record CommandReply(String type, String id, Object result, String code, String detail) {

    public static final String RESULT = "command.result";
    public static final String ERROR = "command.error";

    public static CommandReply result(String id, Object result) {
        return new CommandReply(RESULT, id, result, null, null);
    }

    public static CommandReply error(String id, RealtimeErrorCode code, String detail) {
        return new CommandReply(ERROR, id, null, code.name(), detail);
    }
}
