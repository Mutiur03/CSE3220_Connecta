package com.connecta.backend.meta.service;

/**
 * Meta rejected the connection's token: it expired, or the permission was revoked (Graph code 190 or 200-299).
 * The connection is marked invalid and works again only after it is reconnected. Never carries the token.
 */
public class ChannelTokenExpiredException extends RuntimeException {

    public ChannelTokenExpiredException() {
        super("Meta no longer accepts this channel's access. Reconnect this channel.");
    }
}
