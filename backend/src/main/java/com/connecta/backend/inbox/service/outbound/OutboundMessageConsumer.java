package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.file.service.StoredFileService;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.MessageFailureReason;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.meta.service.channel.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.channel.ChannelClientFactory;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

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

    public boolean handle(UUID messageId) {
        Optional<OutboundJob> claimed = queue.claim(messageId, clock.instant());
        claimed.ifPresent(job -> {
            recordQueueWait(job);
            deliver(job);
        });
        return claimed.isPresent();
    }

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

    private void deleteFile(OutboundJob job) {
        try {
            files.delete(job.organizationId(), job.attachmentFileId());
        } catch (RuntimeException e) {
            log.warn("Could not delete the file of failed reply {}: {}", job.messageId(),
                    e.getClass().getSimpleName());
        }
    }
}
