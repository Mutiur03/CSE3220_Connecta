package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.meta.domain.WebhookObject;

public record MessageChange(Kind kind, WebhookObject channel, String externalMessageId, String text) {
    public static final String UNSENT = "[Unsent]";

    public static MessageChange edit(WebhookObject channel, String externalMessageId, String text) {
        return new MessageChange(Kind.EDIT, channel, externalMessageId, text);
    }

    public static MessageChange unsend(WebhookObject channel, String externalMessageId) {
        return new MessageChange(Kind.UNSEND, channel, externalMessageId, null);
    }

    public String body() {
        return kind == Kind.UNSEND ? UNSENT : text;
    }

    public enum Kind {
        EDIT,
        UNSEND
    }
}
