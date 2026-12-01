package com.connecta.backend.inbox.service;

/**
 * Why a media download failed. Logged instead of the URL, which may carry an access token. A permanent failure
 * comes out the same on every try (the link or the file itself is the problem), so the copy is given up; a
 * transient one depends on the network, DNS or Meta's servers at that moment and is retried by the sweep.
 */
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

    /** True when trying again cannot succeed, so the attachment is never claimed again. */
    public boolean isPermanent() {
        return permanent;
    }
}
