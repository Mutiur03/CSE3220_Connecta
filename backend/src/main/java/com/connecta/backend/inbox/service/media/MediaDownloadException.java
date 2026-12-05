package com.connecta.backend.inbox.service.media;

public class MediaDownloadException extends RuntimeException {
    private final MediaDownloadFailure reason;

    public MediaDownloadException(MediaDownloadFailure reason) {
        super(reason.name());
        this.reason = reason;
    }

    public MediaDownloadFailure reason() {
        return reason;
    }
}
