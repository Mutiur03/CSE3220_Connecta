package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.domain.HistoryImportFailure;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import java.time.Instant;
import java.util.UUID;

/**
 * A connected Facebook Page; {@code id} is the connection id used to disconnect it. The Page token is never returned. {@code historyImportError} is set while the last
 * import of past conversations failed ({@code PERMISSION} or {@code FETCH}), else null.
 * {@code lastWebhookAt} is when a webhook last arrived for the Page, null until one does.
 * {@code webhookSubscriptionFailedAt} is set while the scheduled check could not subscribe the Page to message
 * webhooks (no live messages arrive), else null. {@code lastSyncedAt} is when the Page last synced, null until it
 * does. {@code tokenInvalidAt} is set while Meta rejects the Page token (reconnect needed), else null. A Page
 * token has no expiry of its own.
 */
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
