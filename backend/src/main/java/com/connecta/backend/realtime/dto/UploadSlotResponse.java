package com.connecta.backend.realtime.dto;

/** Where to put a file before sending it over the socket: {@code PUT /api/realtime/uploads/{uploadId}}. */
public record UploadSlotResponse(String uploadId, long expiresInSeconds) {
}
