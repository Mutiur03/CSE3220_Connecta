package com.connecta.backend.meta.service.channel.exception;

public class ChannelDeliveryUnknownException extends RuntimeException {
    public ChannelDeliveryUnknownException(Throwable cause) {
        super("Meta did not confirm the delivery", cause);
    }
}
