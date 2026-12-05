package com.connecta.backend.meta.service.history.exception;

public class ConversationNotLinkedException extends RuntimeException {
    public ConversationNotLinkedException() {
        super("This conversation is not linked to a connected account, so the reply cannot be sent.");
    }
}
