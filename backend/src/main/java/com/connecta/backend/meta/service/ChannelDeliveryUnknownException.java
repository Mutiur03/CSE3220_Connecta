package com.connecta.backend.meta.service;

/**
 * The request may have reached Meta, but no answer came back (read timeout, reset connection, unreadable reply).
 * Meta may have delivered the message, so it is never retried automatically: the webhook echo or the sync stores
 * it if Meta accepted it.
 */
public class ChannelDeliveryUnknownException extends RuntimeException {

    public ChannelDeliveryUnknownException(Throwable cause) {
        super("Meta did not confirm the delivery", cause);
    }
}
