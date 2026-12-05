package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaProcessedMessage;
import com.connecta.backend.meta.domain.WebhookObject;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MetaProcessedMessageRepository extends JpaRepository<MetaProcessedMessage, UUID> {
    boolean existsByOrganizationIdAndObjectAndExternalMessageId(UUID organizationId, WebhookObject object,
            String externalMessageId);
}
