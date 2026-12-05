package com.connecta.backend.meta.service.channel.exception;

public class ChannelConnectionNotFoundException extends RuntimeException {
    public ChannelConnectionNotFoundException() {
        super("Connection not found");
    }
}
