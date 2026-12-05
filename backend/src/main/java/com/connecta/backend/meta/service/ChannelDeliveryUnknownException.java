package com.connecta.backend.meta.service;

public class ChannelDeliveryUnknownException extends RuntimeException {
    public ChannelDeliveryUnknownException(Throwable cause) {
        super("Meta did not confirm the delivery", cause);
    }
}
