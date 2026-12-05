package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.meta.domain.WebhookObject;
import java.time.Instant;
import java.util.List;

public record NormalizedMessage(WebhookObject channel, String externalMessageId, String peerId, Direction direction,
        String text, Instant sentAt, List<NormalizedAttachment> attachments, boolean disappearing) {
    public static final String DISAPPEARING_PHOTO = "[Disappearing photo]";

    public NormalizedMessage {
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }

    public NormalizedMessage(WebhookObject channel, String externalMessageId, String peerId, Direction direction,
            String text, Instant sentAt, List<NormalizedAttachment> attachments) {
        this(channel, externalMessageId, peerId, direction, text, sentAt, attachments, false);
    }

    public NormalizedMessage asDisappearing() {
        return new NormalizedMessage(channel, externalMessageId, peerId, direction, DISAPPEARING_PHOTO, sentAt,
                List.of(), true);
    }

    public boolean isDisappearingEcho() {
        return disappearing && direction == Direction.OUTBOUND;
    }

    public enum Direction {
        INBOUND,
        OUTBOUND
    }
}
