package com.connecta.backend.meta.service.channel.exception;

public class MessagingWindowClosedException extends RuntimeException {
    public MessagingWindowClosedException() {
        super("Meta does not allow a reply to this customer now (reply window closed or policy).");
    }

    public MessagingWindowClosedException(String message) {
        super(message);
    }
}
