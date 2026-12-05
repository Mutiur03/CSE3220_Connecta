package com.connecta.backend.meta.service.history.exception;

public class HistoryImportInProgressException extends RuntimeException {
    public HistoryImportInProgressException() {
        super("An import for this account is already running. Try again when it finishes.");
    }
}
