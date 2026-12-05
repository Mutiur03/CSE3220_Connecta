package com.connecta.backend.meta.service;

public class ChannelSendFailedException extends RuntimeException {
    public ChannelSendFailedException(String message) {
        super(message);
    }

    public ChannelSendFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
