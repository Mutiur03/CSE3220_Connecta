package com.connecta.backend.meta.service.history;

import com.connecta.backend.config.HistoryImportConfig;
import com.connecta.backend.inbox.domain.Channel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

@Slf4j
@Component
class HistoryImportScheduler {
    private final HistoryImportService imports;
    private final Executor executor;

    HistoryImportScheduler(HistoryImportService imports,
            @Qualifier(HistoryImportConfig.EXECUTOR) Executor executor) {
        this.imports = imports;
        this.executor = executor;
    }

    void submit(Channel channel, UUID accountId) {
        submitAll(List.of(new PendingHistoryImport(channel, accountId)));
    }

    void submitAll(List<PendingHistoryImport> pending) {
        int dropped = 0;
        for (PendingHistoryImport job : pending) {
            try {
                executor.execute(() -> runOne(job));
            } catch (RejectedExecutionException e) {
                dropped++;
            }
        }
        if (dropped > 0) {
            log.warn("History import queue is full; {} import(s) wait for the next start", dropped);
        }
    }

    private void runOne(PendingHistoryImport job) {
        try {
            imports.importHistory(job.channel(), job.accountId()).ifPresent(result -> log.info(
                    "History import of {} account {}: {} conversations, {} messages inserted, {} updated,"
                            + " {} unchanged, truncated={}",
                    job.channel(), job.accountId(), result.conversations(), result.messagesInserted(),
                    result.messagesUpdated(), result.messagesUnchanged(), result.truncated()));
        } catch (RuntimeException e) {
            log.warn("History import of {} account {} did not finish: {}", job.channel(), job.accountId(),
                    e.getClass().getSimpleName());
        }
    }
}
