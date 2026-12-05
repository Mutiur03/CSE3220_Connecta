package com.connecta.backend.meta.service.channel;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;

public interface AttachmentChannelClient {
    Channel channel();

    boolean supports(AttachmentKind kind);

    String sendAttachment(Conversation conversation, AttachmentKind kind, String url,
            ReplyEligibility eligibility);
}
