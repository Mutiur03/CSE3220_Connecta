package com.connecta.backend.inbox.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The reply an agent sends. 1000 is Instagram's text limit, the stricter of the two channels. */
public record SendMessageRequest(@NotBlank @Size(max = SendMessageRequest.TEXT_MAX_LENGTH) String text,
        @Pattern(regexp = SendMessageRequest.CLIENT_ID_PATTERN) String clientMessageId) {

    public static final int TEXT_MAX_LENGTH = 1000;
    /** The sender's own name for the reply: letters, digits, dash and underscore, at most the column's 64. */
    public static final String CLIENT_ID_PATTERN = "[A-Za-z0-9_-]{8,64}";

    public SendMessageRequest(String text) {
        this(text, null);
    }
}
