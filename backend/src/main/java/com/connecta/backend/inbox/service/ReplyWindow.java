package com.connecta.backend.inbox.service;

import com.connecta.backend.inbox.domain.ReplyEligibility;
import java.time.Instant;

/** The reply decision for a conversation and when its window ends (null when no reply is allowed). */
public record ReplyWindow(ReplyEligibility eligibility, Instant endsAt) {

    static final ReplyWindow CLOSED = new ReplyWindow(ReplyEligibility.CLOSED, null);
    static final ReplyWindow NO_CUSTOMER_MESSAGE = new ReplyWindow(ReplyEligibility.NO_CUSTOMER_MESSAGE, null);
}
