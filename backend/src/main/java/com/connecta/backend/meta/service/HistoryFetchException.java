package com.connecta.backend.meta.service;

public class HistoryFetchException extends RuntimeException {
    public HistoryFetchException(String message, Throwable cause) {
        super(message, cause);
    }

    public HistoryFetchException(String message) {
        super(message);
    }
}
