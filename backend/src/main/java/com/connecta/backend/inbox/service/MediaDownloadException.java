package com.connecta.backend.inbox.service;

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
