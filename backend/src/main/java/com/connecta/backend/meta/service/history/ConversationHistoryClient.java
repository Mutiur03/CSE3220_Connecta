package com.connecta.backend.meta.service.history;

import com.connecta.backend.inbox.domain.Channel;
import java.util.Iterator;

public interface ConversationHistoryClient {
    Channel channel();

    Iterator<HistoryConversation> conversations(String accountExternalId, String accessToken);

    Iterator<HistoryConversation> conversations(String accountExternalId, String accessToken, HistoryBounds bounds);
}
