package com.connecta.backend.inbox.domain;

public enum AttachmentKind {
    IMAGE("[Photo]"),
    VIDEO("[Video]"),
    AUDIO("[Voice message]"),
    FILE("[Attachment]"),
    LINK("[Shared post]");

    private final String label;

    AttachmentKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
