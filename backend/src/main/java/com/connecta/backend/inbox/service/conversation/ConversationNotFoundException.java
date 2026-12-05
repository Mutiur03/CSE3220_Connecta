package com.connecta.backend.inbox.service.conversation;

public class ConversationNotFoundException extends RuntimeException {
    public ConversationNotFoundException() {
        super("Conversation not found");
    }
}
