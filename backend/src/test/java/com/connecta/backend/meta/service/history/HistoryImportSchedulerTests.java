package com.connecta.backend.meta.service.history;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

class HistoryImportSchedulerTests {
    private final HistoryImportService imports = mock(HistoryImportService.class);
    private final PendingHistoryImport first = new PendingHistoryImport(Channel.MESSENGER, UUID.randomUUID());
    private final PendingHistoryImport second = new PendingHistoryImport(Channel.INSTAGRAM, UUID.randomUUID());

    @Test
    void eachAccountIsItsOwnJob() {
        List<Runnable> jobs = new ArrayList<>();

        new HistoryImportScheduler(imports, jobs::add).submitAll(List.of(first, second));

        assertEquals(2, jobs.size());
        verify(imports, never()).importHistory(any(), any());
        jobs.get(1).run();
        verify(imports).importHistory(Channel.INSTAGRAM, second.accountId());
        verify(imports, never()).importHistory(Channel.MESSENGER, first.accountId());
    }

    @Test
    void aFailedImportDoesNotStopTheNextJob() {
        when(imports.importHistory(Channel.MESSENGER, first.accountId()))
                .thenThrow(new GraphThrottledException(GraphThrottledException.Scope.ACCOUNT, null));

        new HistoryImportScheduler(imports, Runnable::run).submitAll(List.of(first, second));

        verify(imports).importHistory(Channel.INSTAGRAM, second.accountId());
    }

    @Test
    void aFullQueueDropsOnlyTheJobsItCannotTake() {
        List<Runnable> jobs = new ArrayList<>();
        Executor oneSlot = job -> {
            if (!jobs.isEmpty()) {
                throw new RejectedExecutionException("full");
            }
            jobs.add(job);
        };

        assertDoesNotThrow(() -> new HistoryImportScheduler(imports, oneSlot).submitAll(List.of(first, second)));

        assertEquals(1, jobs.size());
    }
}
