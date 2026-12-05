package com.connecta.backend.meta.service.channel;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;

public interface ChannelClient {
    Channel channel();

    void requireSendable(Conversation conversation);

    String send(Conversation conversation, String text, ReplyEligibility eligibility);
}
