package com.connecta.backend.realtime.dto;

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
