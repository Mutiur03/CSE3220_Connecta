package com.connecta.backend.inbox.service;

public record AttachmentUpload(byte[] bytes, String contentType, String fileName) {
}
