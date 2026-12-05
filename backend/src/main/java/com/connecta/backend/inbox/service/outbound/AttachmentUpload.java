package com.connecta.backend.inbox.service.outbound;

public record AttachmentUpload(byte[] bytes, String contentType, String fileName) {
}
