package com.connecta.backend.inbox.service.conversation;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.ConversationStatus;
import com.connecta.backend.inbox.service.assignment.AssigneeScope;

public record ConversationFilter(Channel channel, String participantName, ConversationStatus status,
        AssigneeScope assignee) {
}
