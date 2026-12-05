package com.connecta.backend.inbox.service.outbound;

import com.connecta.backend.inbox.domain.ReplyEligibility;
import java.time.Instant;

public record ReplyWindow(ReplyEligibility eligibility, Instant endsAt) {
    static final ReplyWindow CLOSED = new ReplyWindow(ReplyEligibility.CLOSED, null);
    static final ReplyWindow NO_CUSTOMER_MESSAGE = new ReplyWindow(ReplyEligibility.NO_CUSTOMER_MESSAGE, null);
}
