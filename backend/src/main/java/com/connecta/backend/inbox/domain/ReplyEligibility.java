package com.connecta.backend.inbox.domain;

public enum ReplyEligibility {
    STANDARD,
    HUMAN_AGENT,
    CLOSED,
    NO_CUSTOMER_MESSAGE;

    public boolean allowsReply() {
        return this == STANDARD || this == HUMAN_AGENT;
    }
}
