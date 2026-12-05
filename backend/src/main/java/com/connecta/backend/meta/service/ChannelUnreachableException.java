package com.connecta.backend.meta.service;

public class ChannelUnreachableException extends ChannelSendFailedException {
    public ChannelUnreachableException(Throwable cause) {
        super("Meta send failed", cause);
    }
}
