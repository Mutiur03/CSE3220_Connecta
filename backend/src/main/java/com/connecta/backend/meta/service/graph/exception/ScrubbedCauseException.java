package com.connecta.backend.meta.service.graph.exception;

import java.util.regex.Pattern;

public final class ScrubbedCauseException extends RuntimeException {
    private static final String REDACTED = "[redacted]";

    private static final Pattern QUERY = Pattern.compile("\\?[^\\s\"'>)]*");
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(access_token|client_secret|fb_exchange_token|ig_exchange_token|code)=[^&\\s\"']+");

    private ScrubbedCauseException(String message, Throwable cause) {
        super(message, cause);
    }

    public static Throwable of(Throwable original) {
        if (original == null) {
            return null;
        }
        ScrubbedCauseException copy = new ScrubbedCauseException(
                original.getClass().getName() + ": " + scrub(original.getMessage()), of(original.getCause()));
        copy.setStackTrace(original.getStackTrace());
        return copy;
    }

    static String scrub(String message) {
        if (message == null) {
            return null;
        }
        String noQuery = QUERY.matcher(message).replaceAll("?" + REDACTED);
        return CREDENTIAL.matcher(noQuery).replaceAll("$1=" + REDACTED);
    }
}
