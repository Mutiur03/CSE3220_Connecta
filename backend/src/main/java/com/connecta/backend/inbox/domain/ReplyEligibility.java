package com.connecta.backend.inbox.domain;

/**
 * Whether an agent may reply to a conversation now, under Meta's messaging windows. Decided by
 * {@code MessagingEligibilityService} from the customer's latest message.
 */
public enum ReplyEligibility {
    /** The customer wrote within the standard window: send as a plain response. */
    STANDARD,
    /** Past the standard window but inside the Human Agent window, and the channel is approved for the tag. */
    HUMAN_AGENT,
    /** Outside every window the channel may use. */
    CLOSED,
    /** The customer never wrote, so there is no window to reply in. */
    NO_CUSTOMER_MESSAGE;

    public boolean allowsReply() {
        return this == STANDARD || this == HUMAN_AGENT;
    }
}
