package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.domain.HistoryImportFailure;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import java.time.Instant;

/**
 * A connected Facebook Page. The Page token is never returned. {@code historyImportError} is set while the last
 * import of past conversations failed ({@code PERMISSION} or {@code FETCH}), else null.
 * {@code lastWebhookAt} is when a webhook last arrived for the Page, null until one does.
 * {@code webhookSubscriptionFailedAt} is set while the scheduled check could not subscribe the Page to message
 * webhooks (no live messages arrive), else null.
 */
public record MetaPageResponse(String pageId, String name, Instant connectedAt,
        HistoryImportFailure historyImportError, Instant historyImportFailedAt, Instant lastWebhookAt,
        Instant webhookSubscriptionFailedAt) {

    public static MetaPageResponse from(MetaConnectedPage page) {
        return new MetaPageResponse(page.getPageId(), page.getPageName(), page.getUpdatedAt(),
                page.getHistoryImportError(), page.getHistoryImportFailedAt(), page.getLastWebhookAt(),
                page.getWebhookSubscriptionFailedAt());
    }
}
