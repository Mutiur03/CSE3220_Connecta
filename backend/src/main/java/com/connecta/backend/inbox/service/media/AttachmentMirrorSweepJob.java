package com.connecta.backend.inbox.service.media;

import com.connecta.backend.common.service.AdvisoryLockService;
import com.connecta.backend.config.AttachmentMirrorConfig;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class AttachmentMirrorSweepJob {
    static final String LOCK = "job:attachment-mirror-sweep";

    private final AttachmentMirrorService mirror;
    private final Executor executor;
    private final AdvisoryLockService locks;

    public AttachmentMirrorSweepJob(AttachmentMirrorService mirror,
            @Qualifier(AttachmentMirrorConfig.EXECUTOR) Executor executor, AdvisoryLockService locks) {
        this.mirror = mirror;
        this.executor = executor;
        this.locks = locks;
    }

    @Scheduled(fixedDelayString = "${app.attachments.mirror-sweep-delay:5m}",
            initialDelayString = "${app.attachments.mirror-sweep-delay:5m}")
    public void sweep() {
        executor.execute(this::copyBatch);
    }

    private void copyBatch() {
        try {
            locks.runExclusively(LOCK, () -> {
                int copied = mirror.mirrorPending();
                if (copied > 0) {
                    log.info("Attachment sweep copied {} files", copied);
                }
            });
        } catch (RuntimeException e) {
            log.warn("Attachment sweep failed: {}", e.getClass().getSimpleName());
        }
    }
}
