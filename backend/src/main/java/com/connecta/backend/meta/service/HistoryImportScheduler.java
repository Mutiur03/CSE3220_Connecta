package com.connecta.backend.meta.service;

import com.connecta.backend.config.HistoryImportConfig;
import com.connecta.backend.inbox.domain.Channel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Runs history imports off the request thread on the bounded history import executor, one job per account, so a
 * large account never holds up the others behind it in one long job. A full queue drops the job (the startup
 * catch-up retries it, since the account stays unmarked); a failed import is logged by type only, never with a
 * token, a Meta error text or customer data. Nothing here ever throws to the caller.
 */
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

    /** Imports one account in the background. */
    void submit(Channel channel, UUID accountId) {
        submitAll(List.of(new PendingHistoryImport(channel, accountId)));
    }

    /** Imports the accounts in the background, one job each; those the queue cannot take wait for the next start. */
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
