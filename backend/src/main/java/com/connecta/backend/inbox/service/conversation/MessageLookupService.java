package com.connecta.backend.inbox.service.conversation;

import com.connecta.backend.config.AttachmentMirrorProperties;
import com.connecta.backend.inbox.dto.MessageResponse;
import com.connecta.backend.inbox.repository.MessageAttachmentRepository;
import com.connecta.backend.inbox.repository.MessageRepository;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MessageLookupService {
    private final MessageRepository messages;
    private final MessageAttachmentRepository attachments;
    private final AttachmentMirrorProperties settings;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Optional<MessageResponse> find(UUID organizationId, UUID messageId) {
        return messages.findByIdAndOrganizationId(messageId, organizationId)
                .map(message -> MessageResponse.from(message, attachments.findByMessage(organizationId,
                        List.of(messageId)).getOrDefault(messageId, List.of()),
                        clock.instant().minus(settings.mirrorMaxAge())));
    }
}
