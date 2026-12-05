package com.connecta.backend.meta.service.history.exception;

public class HistoryFetchException extends RuntimeException {
    public HistoryFetchException(String message, Throwable cause) {
        super(message, cause);
    }

    public HistoryFetchException(String message) {
        super(message);
    }
}
