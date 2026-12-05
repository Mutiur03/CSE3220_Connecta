package com.connecta.backend.meta.domain;

import java.util.Optional;

public enum WebhookObject {
    PAGE("page"),
    INSTAGRAM("instagram");

    private final String metaName;

    WebhookObject(String metaName) {
        this.metaName = metaName;
    }

    public static Optional<WebhookObject> fromMetaName(String metaName) {
        for (WebhookObject object : values()) {
            if (object.metaName.equals(metaName)) {
                return Optional.of(object);
            }
        }
        return Optional.empty();
    }
}
