package com.connecta.backend.inbox.service;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.meta.service.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.ChannelClientFactory;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Sends the replies the broker delivers, one shard at a time (consumer of the producer-consumer queue; the
 * listeners are registered by {@code OutboundQueueConfig}, one consumer thread per shard). A message is only a
 * reply id: {@link #handle} claims it from {@link OutboundMessageQueue} (a reply that is not QUEUED, not due or
 * behind an earlier unsent one is skipped) and calls Meta through the channel adapter. Then, forward only:
 * <ul>
 * <li>accepted: SENT with Meta's id;</li>
 * <li>certainly not delivered and worth another try (throttled, or Meta unreachable): QUEUED again, due after a
 * wait chosen by {@link OutboundRetryPolicy}, until its attempt limit, then FAILED;</li>
 * <li>refused for good (window closed, token rejected, bad recipient): FAILED with the reason, and a stored
 * attachment file is deleted;</li>
 * <li>unknown (the request may have reached Meta): UNCERTAIN, and never sent again.</li>
 * </ul>
 * A reply is acknowledged whatever happens, so the broker never redelivers in a loop: a result that could not be
 * stored leaves the reply SENDING, which the sweeper turns into UNCERTAIN. Logs ids and exception classes only.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboundMessageConsumer {

    private final OutboundMessageQueue queue;
    private final ChannelClientFactory channels;
    private final AttachmentChannelClientFactory attachmentChannels;
    private final MessagingEligibilityService eligibility;
    private final StoredFileService files;
    private final OutboundRetryPolicy retryPolicy;
    private final OutboundDeliveryMetrics metrics;
    private final Clock clock;

    /** The broker's entry point: a malformed or failing message is logged and acknowledged, never redelivered. */
    public void onMessage(String messageId) {
        try {
            handle(UUID.fromString(messageId));
        } catch (IllegalArgumentException e) {
            log.warn("Outbound queue message is not a reply id, dropped");
        } catch (RuntimeException e) {
            log.warn("Outbound reply {} left unfinished, the sweeper decides: {}", messageId,
                    e.getClass().getSimpleName());
        }
    }

    /** Claims and sends one reply. Returns false when it was not taken. */
    public boolean handle(UUID messageId) {
        Optional<OutboundJob> claimed = queue.claim(messageId, clock.instant());
        claimed.ifPresent(job -> {
            recordQueueWait(job);
            deliver(job);
        });
        return claimed.isPresent();
    }

    /** First claim only: after a retry the extra wait is part of the delivery time, recorded at the end. */
    private void recordQueueWait(OutboundJob job) {
        if (job.attempt() == 1 && job.queuedAt() != null) {
            metrics.queueWaited(Duration.between(job.queuedAt(), clock.instant()));
        }
    }

    private void recordDelivery(OutboundJob job, OutboundDeliveryMetrics.Outcome outcome) {
        if (job.queuedAt() != null) {
            metrics.delivered(outcome, Duration.between(job.queuedAt(), clock.instant()));
        }
    }

    private void markUncertain(OutboundJob job) {
        if (queue.markUncertain(job)) {
            recordDelivery(job, OutboundDeliveryMetrics.Outcome.UNCERTAIN);
        }
    }

    private void deliver(OutboundJob job) {
        String externalId;
        try {
            externalId = send(job);
        } catch (RuntimeException failure) {
            settle(job, OutboundFailure.of(failure), failure);
            return;
        }
        storeSent(job, externalId);
    }

    /**
     * Meta accepted the reply. If that cannot be stored (for example Meta's id is already on another row), the reply
     * becomes UNCERTAIN at once instead of staying SENDING until the sweeper's timeout, which would hold every reply
     * behind it. It is not sent again either way. If even that update fails, the sweeper is still the net.
     */
    private void storeSent(OutboundJob job, String externalId) {
        try {
            if (queue.markSent(job, externalId)) {
                recordDelivery(job, OutboundDeliveryMetrics.Outcome.SENT);
            } else {
                log.info("Outbound reply {} was confirmed by Meta's echo first", job.messageId());
            }
        } catch (RuntimeException e) {
            log.warn("Outbound reply {} was accepted by Meta but its result could not be stored: {}",
                    job.messageId(), e.getClass().getSimpleName());
            markUncertain(job);
        }
    }

    private String send(OutboundJob job) {
        Conversation conversation = queue.conversationOf(job);
        ReplyEligibility allowed = eligibility.requireReplyAllowed(conversation);
        if (job.hasAttachment()) {
            return attachmentChannels.forChannel(conversation.getChannel()).sendAttachment(conversation,
                    job.attachmentKind(), files.publicUrl(job.attachmentFileId()), allowed);
        }
        return channels.forChannel(conversation.getChannel()).send(conversation, job.text(), allowed);
    }

    private void settle(OutboundJob job, OutboundFailure outcome, RuntimeException failure) {
        log.warn("Outbound reply {} attempt {}: {} ({})", job.messageId(), job.attempt(), outcome.outcome(),
                failure.getClass().getSimpleName());
        switch (outcome.outcome()) {
            case UNCERTAIN -> markUncertain(job);
            case FAIL -> giveUp(job, outcome.reason());
            case RETRY -> retryOrGiveUp(job, retryPolicy.afterThrottle(job.attempt(), outcome.retryAfter()));
            case RETRY_UNREACHABLE -> retryOrGiveUp(job, retryPolicy.afterUnreachable(job.attempt()));
        }
    }

    private void retryOrGiveUp(OutboundJob job, Optional<Duration> wait) {
        if (wait.isEmpty()) {
            giveUp(job, MessageFailureReason.RETRIES_EXHAUSTED);
            return;
        }
        queue.requeue(job, clock.instant().plus(wait.get()));
    }

    private void giveUp(OutboundJob job, MessageFailureReason reason) {
        if (!queue.fail(job, reason)) {
            return;
        }
        recordDelivery(job, OutboundDeliveryMetrics.Outcome.FAILED);
        if (job.hasAttachment()) {
            deleteFile(job);
        }
    }

    /** The file is not needed any more; a failed delete only leaves an orphan, which is logged. */
    private void deleteFile(OutboundJob job) {
        try {
            files.delete(job.organizationId(), job.attachmentFileId());
        } catch (RuntimeException e) {
            log.warn("Could not delete the file of failed reply {}: {}", job.messageId(),
                    e.getClass().getSimpleName());
        }
    }
}
