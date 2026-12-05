package com.connecta.backend.meta.service;

import java.util.List;

public record HistoryConversation(String peerId, String peerName, List<NormalizedMessage> messages,
        boolean moreMessages) {
}
