package com.connecta.backend.realtime.service.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.connecta.backend.inbox.service.assignment.exception.AssignmentUnchangedException;
import com.connecta.backend.inbox.service.outbound.exception.SendRateLimitedException;
import com.connecta.backend.org.service.member.exception.MemberNotFoundException;
import com.connecta.backend.realtime.dto.RealtimeErrorCode;
import com.connecta.backend.realtime.service.command.exception.InvalidCommandException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class RealtimeFailuresTests {
    @Test
    void mapsEachKnownFailureToItsCode() {
        assertThat(RealtimeFailures.codeOf(new InvalidCommandException("x"))).isEqualTo(RealtimeErrorCode.INVALID);
        assertThat(RealtimeFailures.codeOf(new MemberNotFoundException())).isEqualTo(RealtimeErrorCode.NOT_FOUND);
        assertThat(RealtimeFailures.codeOf(new AccessDeniedException("no"))).isEqualTo(RealtimeErrorCode.FORBIDDEN);
        assertThat(RealtimeFailures.codeOf(new AssignmentUnchangedException())).isEqualTo(RealtimeErrorCode.REFUSED);
        assertThat(RealtimeFailures.codeOf(new IllegalStateException())).isEqualTo(RealtimeErrorCode.UNAVAILABLE);
    }

    @Test
    void aRateLimitCarriesItsWaitInWholeSecondsAtLeastOne() {
        assertThat(RealtimeFailures.retryAfterSeconds(new SendRateLimitedException(Duration.ofMillis(200))))
                .isEqualTo(1L);
        assertThat(RealtimeFailures.retryAfterSeconds(new IllegalStateException())).isNull();
    }

    @Test
    void neverShowsTheMessageOfAnUnexpectedOrNotFoundFailure() {
        assertThat(RealtimeFailures.detailOf(RealtimeErrorCode.UNAVAILABLE, new IllegalStateException("secret")))
                .doesNotContain("secret");
        assertThat(RealtimeFailures.detailOf(RealtimeErrorCode.NOT_FOUND, new MemberNotFoundException()))
                .isEqualTo(RealtimeFailures.NOT_FOUND_DETAIL);
    }
}
