package com.connecta.backend.meta.service.graph.exception;

import com.connecta.backend.meta.service.history.exception.HistoryFetchException;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

public class GraphThrottledException extends HistoryFetchException {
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

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }
}
