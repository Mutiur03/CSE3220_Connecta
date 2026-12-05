package com.connecta.backend.meta.service.channel.exception;

public class ChannelUnreachableException extends ChannelSendFailedException {
    public ChannelUnreachableException(Throwable cause) {
        super("Meta send failed", cause);
    }
}
