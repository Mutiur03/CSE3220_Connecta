package com.connecta.backend.inbox.service.outbound.exception;

public class AttachmentTooLargeException extends RuntimeException {
    private static final long MEGABYTE = 1024L * 1024;

    public AttachmentTooLargeException(long maxBytes) {
        super("The file is larger than the " + readable(maxBytes) + " limit.");
    }

    private static String readable(long bytes) {
        return bytes % MEGABYTE == 0 ? bytes / MEGABYTE + " MB" : bytes + " byte";
    }
}
