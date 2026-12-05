package com.connecta.backend.inbox.service.media;

public enum MediaDownloadFailure {
    INVALID_URL(true),
    NOT_HTTPS(true),
    HOST_NOT_ALLOWED(true),
    UNRESOLVABLE_HOST(false),
    PRIVATE_ADDRESS(false),
    TOO_MANY_REDIRECTS(false),
    HTTP_ERROR(false),
    TOO_LARGE(true),
    EMPTY(true),
    NETWORK(false);

    private final boolean permanent;

    MediaDownloadFailure(boolean permanent) {
        this.permanent = permanent;
    }

    public boolean isPermanent() {
        return permanent;
    }
}
