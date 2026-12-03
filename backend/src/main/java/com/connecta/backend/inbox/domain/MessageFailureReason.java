package com.connecta.backend.inbox.domain;

/**
 * Why an outbound message was refused for good: the reply window or a policy, Meta's token rejection, any other
 * rejection, or too many throttled or unreachable attempts.
 */
public enum MessageFailureReason {
    WINDOW_CLOSED,
    SEND_FAILED,
    TOKEN_INVALID,
    RETRIES_EXHAUSTED
}
