package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.domain.HistoryImportFailure;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import java.time.Instant;
import java.util.UUID;

public record MetaPageResponse(UUID id, String pageId, String name, Instant connectedAt,
        HistoryImportFailure historyImportError, Instant historyImportFailedAt, Instant lastWebhookAt,
        Instant webhookSubscriptionFailedAt,
        Instant lastSyncedAt, Instant tokenInvalidAt) {
    public static MetaPageResponse from(MetaConnectedPage page) {
        return new MetaPageResponse(page.getId(), page.getPageId(), page.getPageName(), page.getUpdatedAt(),
                page.getHistoryImportError(), page.getHistoryImportFailedAt(), page.getLastWebhookAt(),
                page.getWebhookSubscriptionFailedAt(), page.getLastSyncedAt(), page.getTokenInvalidAt());
    }
}
