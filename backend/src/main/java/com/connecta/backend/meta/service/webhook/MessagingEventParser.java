package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.MessageStatus;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.webhook.NormalizedMessage.Direction;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
public class MessagingEventParser {
    private static final String MESSAGING = "messaging";
    private static final String ATTACHMENTS = "attachments";
    private static final String NAME = "name";
    private static final String MESSAGE = "message";
    private static final String MID = "mid";

    private static final Map<String, AttachmentKind> KINDS = Map.of(
            "image", AttachmentKind.IMAGE,
            "video", AttachmentKind.VIDEO,
            "audio", AttachmentKind.AUDIO,
            "file", AttachmentKind.FILE);

    private static final Map<String, String> LINK_TITLES = Map.of(
            "share", NormalizedAttachment.SHARED_POST,
            "ig_reel", NormalizedAttachment.SHARED_POST,
            "reel", NormalizedAttachment.SHARED_POST,
            "story_mention", "Story mention");

    private static final Map<String, String> IMAGE_TITLES = Map.of("ig_post", NormalizedAttachment.SHARED_POST);

    private static final Map<String, String> EPHEMERAL_LABELS = Map.of("ephemeral",
            NormalizedMessage.DISAPPEARING_PHOTO);

    public List<NormalizedMessage> parse(WebhookObject object, JsonNode entry) {
        List<NormalizedMessage> messages = new ArrayList<>();
        for (JsonNode event : entry.path(MESSAGING)) {
            parseOne(object, event).ifPresent(messages::add);
        }
        return messages;
    }

    public List<MessageChange> parseChanges(WebhookObject object, JsonNode entry) {
        List<MessageChange> changes = new ArrayList<>();
        for (JsonNode event : entry.path(MESSAGING)) {
            changeOf(object, event).ifPresent(changes::add);
        }
        return changes;
    }

    public List<StatusReceipt> parseReceipts(WebhookObject object, JsonNode entry) {
        List<StatusReceipt> receipts = new ArrayList<>();
        for (JsonNode event : entry.path(MESSAGING)) {
            String peerId = event.path("sender").path("id").asText("");
            if (peerId.isBlank()) {
                continue;
            }
            receiptOf(object, peerId, event.path("delivery"), MessageStatus.DELIVERED).ifPresent(receipts::add);
            receiptOf(object, peerId, event.path("read"), MessageStatus.READ).ifPresent(receipts::add);
        }
        return receipts;
    }

    private static Optional<StatusReceipt> receiptOf(WebhookObject object, String peerId, JsonNode receipt,
            MessageStatus status) {
        long watermark = receipt.path("watermark").asLong(0);
        if (watermark > 0) {
            return Optional.of(StatusReceipt.upTo(status, object, peerId, Instant.ofEpochMilli(watermark)));
        }
        String mid = receipt.path(MID).asText("");
        if (!mid.isBlank()) {
            return Optional.of(StatusReceipt.upToMessage(status, object, peerId, mid));
        }
        return Optional.empty();
    }

    private static Optional<MessageChange> changeOf(WebhookObject object, JsonNode event) {
        JsonNode edit = event.path("message_edit");
        String editedMid = edit.path(MID).asText("");
        if (!editedMid.isBlank() && edit.hasNonNull("text")) {
            return Optional.of(MessageChange.edit(object, editedMid, edit.path("text").asText()));
        }
        JsonNode message = event.path(MESSAGE);
        String mid = message.path(MID).asText("");
        if (isDeleted(message) && !mid.isBlank()) {
            return Optional.of(MessageChange.unsend(object, mid));
        }
        return Optional.empty();
    }

    private static boolean isDeleted(JsonNode message) {
        return message.path("is_deleted").asBoolean(false);
    }

    private static Optional<NormalizedMessage> parseOne(WebhookObject object, JsonNode event) {
        JsonNode message = event.path(MESSAGE);
        String mid = message.path(MID).asText("");
        List<NormalizedAttachment> attachments = attachmentsOf(message);
        String text = textOf(message, attachments);
        boolean disappearing = isEphemeral(message);
        if (mid.isBlank() || text == null || isDeleted(message)) {
            return Optional.empty();
        }
        boolean echo = message.path("is_echo").asBoolean(false);

        String peerId = echo ? event.path("recipient").path("id").asText("") : event.path("sender").path("id").asText("");
        if (peerId.isBlank()) {
            return Optional.empty();
        }
        Instant sentAt = Instant.ofEpochMilli(event.path("timestamp").asLong(0));
        Direction direction = echo ? Direction.OUTBOUND : Direction.INBOUND;
        return Optional.of(new NormalizedMessage(object, mid, peerId, direction, text, sentAt, attachments,
                disappearing));
    }

    private static String textOf(JsonNode message, List<NormalizedAttachment> kept) {
        if (message.hasNonNull("text") && !message.path("text").asText().isBlank()) {
            return message.path("text").asText();
        }
        if (!kept.isEmpty()) {
            return kept.get(0).label();
        }
        JsonNode attachments = message.path(ATTACHMENTS);
        if (isEphemeral(message)) {
            return EPHEMERAL_LABELS.get(attachments.get(0).path("type").asText(""));
        }
        if (attachments.isArray() && !attachments.isEmpty()) {
            return kindOf(attachments.get(0)).orElse(AttachmentKind.FILE).label();
        }
        return null;
    }

    private static boolean isEphemeral(JsonNode message) {
        JsonNode attachments = message.path(ATTACHMENTS);
        return attachments.isArray() && !attachments.isEmpty()
                && EPHEMERAL_LABELS.containsKey(attachments.get(0).path("type").asText(""));
    }

    private static List<NormalizedAttachment> attachmentsOf(JsonNode message) {
        JsonNode attachments = message.path(ATTACHMENTS);
        List<NormalizedAttachment> found = new ArrayList<>();
        if (!attachments.isArray()) {
            return found;
        }
        for (JsonNode attachment : attachments) {
            toAttachment(attachment).ifPresent(found::add);
        }
        return found;
    }

    private static Optional<NormalizedAttachment> toAttachment(JsonNode attachment) {
        JsonNode payload = attachment.path("payload");
        String url = payload.path("url").asText("");
        String type = attachment.path("type").asText("");
        String imageTitle = IMAGE_TITLES.get(type);
        if (imageTitle != null) {
            return NormalizedAttachment.of(AttachmentKind.IMAGE, url, imageTitle, null);
        }
        String linkTitle = LINK_TITLES.get(type);
        if (linkTitle != null) {
            return NormalizedAttachment.link(url, linkTitle);
        }
        String name = payload.path(NAME).asText(attachment.path(NAME).asText(""));
        return kindOf(attachment).flatMap(kind -> NormalizedAttachment.of(kind, url, name, null));
    }

    private static Optional<AttachmentKind> kindOf(JsonNode attachment) {
        return Optional.ofNullable(KINDS.get(attachment.path("type").asText("")));
    }
}
