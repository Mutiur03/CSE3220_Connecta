package com.connecta.backend.meta.service;

public record HistoryImportResult(int conversations, int messagesInserted, int messagesUpdated,
        int messagesUnchanged, boolean truncated) {
}
