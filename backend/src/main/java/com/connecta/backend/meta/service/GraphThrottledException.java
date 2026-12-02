package com.connecta.backend.meta.service;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * Graph throttled a read, or its usage headers say the limit is close. A fetch failure, so every caller that
 * handles one keeps working; {@link GraphRateLimiter} turns it into a back-off of the account or of the whole app.
 */
public class GraphThrottledException extends HistoryFetchException {

    /** Who is limited: the whole Meta app (every account waits) or one Page or Instagram account. */
    public enum Scope { APP, ACCOUNT }

    private final Scope scope;
    private final Duration retryAfter;

    public GraphThrottledException(Scope scope, Duration retryAfter) {
        super("Meta is throttling the " + scope.name().toLowerCase(Locale.ROOT));
        this.scope = scope;
        this.retryAfter = retryAfter;
    }

    public Scope scope() {
        return scope;
    }

    /** How long Meta says the limit lasts, when it says so. */
    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
