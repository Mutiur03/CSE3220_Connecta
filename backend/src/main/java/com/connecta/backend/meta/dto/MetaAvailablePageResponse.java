package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.service.oauth.MetaAvailablePage;

public record MetaAvailablePageResponse(String pageId, String name, boolean connected) {
    public static MetaAvailablePageResponse from(MetaAvailablePage page) {
        return new MetaAvailablePageResponse(page.pageId(), page.name(), page.connected());
    }
}
