package com.connecta.backend.inbox.service.assignment;

import com.connecta.backend.inbox.domain.AssignmentSource;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.repository.ConversationAssignmentRepository;
import com.connecta.backend.inbox.repository.ConversationRepository;
import com.connecta.backend.inbox.service.conversation.ConversationNotFoundException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AutoAssignmentService {
    private final ConversationRepository conversations;
    private final ConversationAssignmentRepository history;
    private final AssignmentStrategyFactory strategies;
    private final ApplicationEventPublisher publisher;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void assignIfUnassigned(UUID organizationId, UUID conversationId) {
        Conversation conversation = conversations.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);
        if (conversation.getAssignee() != null) {
            return;
        }
        strategies.forOrganization(organizationId).choose(conversation).ifPresentOrElse(member -> {
            history.save(conversation.assignTo(member, null, AssignmentSource.AUTO_ROUND_ROBIN));
            publisher.publishEvent(new AssignmentChangedEvent(organizationId, conversationId, member.getId()));
            log.debug("Conversation {} assigned to member {}", conversationId, member.getId());
        }, () -> log.debug("No available agent for conversation {}", conversationId));
    }
}
