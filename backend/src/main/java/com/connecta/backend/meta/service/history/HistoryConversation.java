package com.connecta.backend.meta.service.history;

import com.connecta.backend.meta.service.webhook.NormalizedMessage;
import java.util.List;

public record HistoryConversation(String peerId, String peerName, List<NormalizedMessage> messages,
        boolean moreMessages) {
}
