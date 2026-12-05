package com.connecta.backend.meta.service.history.exception;

public class HistoryPermissionException extends RuntimeException {
    public HistoryPermissionException() {
        super("Meta did not allow reading conversations. Reconnect the account and accept the messaging permissions.");
    }
}
