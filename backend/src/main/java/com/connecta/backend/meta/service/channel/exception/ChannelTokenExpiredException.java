package com.connecta.backend.meta.service.channel.exception;

public class ChannelTokenExpiredException extends RuntimeException {
    public ChannelTokenExpiredException() {
        super("Meta no longer accepts this channel's access. Reconnect this channel.");
    }
}
