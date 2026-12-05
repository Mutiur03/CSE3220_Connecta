package com.connecta.backend.meta.service;

public class ChannelConnectionNotFoundException extends RuntimeException {
    public ChannelConnectionNotFoundException() {
        super("Connection not found");
    }
}
