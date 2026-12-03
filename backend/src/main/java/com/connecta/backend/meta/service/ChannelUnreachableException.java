package com.connecta.backend.meta.service;

/**
 * Meta could not be reached at all (connection refused, connect timeout, unknown host), so the request cannot have
 * left: the send is certain not to have happened and may be tried again.
 */
public class ChannelUnreachableException extends ChannelSendFailedException {

    public ChannelUnreachableException(Throwable cause) {
        super("Meta send failed", cause);
    }
}
