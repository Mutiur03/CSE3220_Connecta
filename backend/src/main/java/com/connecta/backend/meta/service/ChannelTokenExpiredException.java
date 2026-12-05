package com.connecta.backend.meta.service;

public class ChannelTokenExpiredException extends RuntimeException {
    public ChannelTokenExpiredException() {
        super("Meta no longer accepts this channel's access. Reconnect this channel.");
    }
}
