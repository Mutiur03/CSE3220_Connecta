package com.connecta.backend.realtime.service;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.inbox.dto.SendMessageRequest;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * The {@code args} object of one socket command, read with the same limits the REST endpoints declare with Bean
 * Validation. A missing or malformed argument is an {@link InvalidCommandException}.
 */
public record CommandArgs(JsonNode node) {

    /** A required UUID. */
    public UUID uuid(String name) {
        UUID value = optionalUuid(name);
        if (value == null) {
            throw new InvalidCommandException(name + " is required");
        }
        return value;
    }

    /** A UUID, or null when it is absent or JSON null. */
    public UUID optionalUuid(String name) {
        String text = optionalText(name);
        try {
            return text == null ? null : UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            throw new InvalidCommandException(name + " must be an id");
        }
    }

    /** A string, or null when it is absent or JSON null. */
    public String optionalText(String name) {
        JsonNode value = node.path(name);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new InvalidCommandException(name + " must be text");
        }
        return value.asString();
    }

    /** Message text: required, stripped, 1 to {@link SendMessageRequest#TEXT_MAX_LENGTH} characters. */
    public String messageText(String name) {
        String text = optionalText(name);
        String stripped = text == null ? "" : text.strip();
        if (stripped.isEmpty() || stripped.length() > SendMessageRequest.TEXT_MAX_LENGTH) {
            throw new InvalidCommandException("Write a message of 1 to " + SendMessageRequest.TEXT_MAX_LENGTH
                    + " characters");
        }
        return stripped;
    }

    /** A required boolean. */
    public boolean bool(String name) {
        JsonNode value = node.path(name);
        if (!value.isBoolean()) {
            throw new InvalidCommandException(name + " must be true or false");
        }
        return value.asBoolean();
    }

    /** An enum constant by name, or null when absent. */
    public <E extends Enum<E>> E optionalEnum(String name, Class<E> type) {
        String text = optionalText(name);
        try {
            return text == null ? null : Enum.valueOf(type, text);
        } catch (IllegalArgumentException e) {
            throw new InvalidCommandException(name + " is not a known value");
        }
    }

    /** A required enum constant by name. */
    public <E extends Enum<E>> E requiredEnum(String name, Class<E> type) {
        E value = optionalEnum(name, type);
        if (value == null) {
            throw new InvalidCommandException(name + " is required");
        }
        return value;
    }

    /** The zero-based {@code page}, 0 when absent. */
    public int page() {
        return intIn("page", 0, 0, Integer.MAX_VALUE);
    }

    /** The page {@code size}, the REST default when absent, at most the REST maximum. */
    public int size() {
        return intIn("size", PageResponse.DEFAULT_SIZE, 1, PageResponse.MAX_SIZE);
    }

    private int intIn(String name, int fallback, int min, int max) {
        JsonNode value = node.path(name);
        if (value.isMissingNode() || value.isNull()) {
            return fallback;
        }
        if (!value.isInt() || value.asInt() < min || value.asInt() > max) {
            throw new InvalidCommandException(name + " must be a whole number from " + min + " to " + max);
        }
        return value.asInt();
    }
}
