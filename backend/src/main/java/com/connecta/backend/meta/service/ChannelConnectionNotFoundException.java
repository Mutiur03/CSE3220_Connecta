package com.connecta.backend.meta.service;

/** The connected Page or Instagram account does not exist in this organization (also another tenant's id). */
public class ChannelConnectionNotFoundException extends RuntimeException {

    public ChannelConnectionNotFoundException() {
        super("Connection not found");
    }
}
