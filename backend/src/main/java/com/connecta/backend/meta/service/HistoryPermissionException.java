package com.connecta.backend.meta.service;

public class HistoryPermissionException extends RuntimeException {
    public HistoryPermissionException() {
        super("Meta did not allow reading conversations. Reconnect the account and accept the messaging permissions.");
    }
}
