package com.connecta.backend.meta.service;

import com.connecta.backend.meta.domain.WebhookObject;

/**
 * A change Meta reports to a message it sent before: an edit (new text) or an unsend. It names the message only by
 * Meta's message id, which is the original one, so it is applied to the stored row instead of creating a message.
 *
 * @param kind what happened to the message
 * @param channel the product the change came through
 * @param externalMessageId Meta's id of the changed message
 * @param text the new text of an edit; null for an unsend
 */
public record MessageChange(Kind kind, WebhookObject channel, String externalMessageId, String text) {

    /** The body that replaces the text of a message the customer unsent. */
    public static final String UNSENT = "[Unsent]";

    public static MessageChange edit(WebhookObject channel, String externalMessageId, String text) {
        return new MessageChange(Kind.EDIT, channel, externalMessageId, text);
    }

    public static MessageChange unsend(WebhookObject channel, String externalMessageId) {
        return new MessageChange(Kind.UNSEND, channel, externalMessageId, null);
    }

    /** The body the stored message should have after this change. */
    public String body() {
        return kind == Kind.UNSEND ? UNSENT : text;
    }

    public enum Kind {
        EDIT,
        UNSEND
    }
}
