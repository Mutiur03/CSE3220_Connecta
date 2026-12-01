package com.connecta.backend.meta.service;

/**
 * No reply is allowed: the customer's reply window is closed, the customer never wrote, or Meta refused for that
 * reason or a messaging policy.
 */
public class MessagingWindowClosedException extends RuntimeException {

    public MessagingWindowClosedException() {
        super("Meta does not allow a reply to this customer now (reply window closed or policy).");
    }

    public MessagingWindowClosedException(String message) {
        super(message);
    }
}
