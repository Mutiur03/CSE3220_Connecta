package com.connecta.backend.file.service;

public record StoredFileContent(String contentType, String fileName, byte[] bytes) {
}
