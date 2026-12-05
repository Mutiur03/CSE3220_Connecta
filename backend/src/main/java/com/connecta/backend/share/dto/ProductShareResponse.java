package com.connecta.backend.share.dto;

import com.connecta.backend.inbox.dto.MessageResponse;
import java.util.List;

public record ProductShareResponse(List<MessageResponse> messages) {
    public ProductShareResponse {
        messages = List.copyOf(messages);
    }
}
