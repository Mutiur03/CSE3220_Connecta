package com.connecta.backend.meta.service;

public class ChannelNotConnectedException extends RuntimeException {
    public ChannelNotConnectedException() {
        super("No connected account for this channel. Connect it on the Integrations page.");
    }
}
