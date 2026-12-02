package com.connecta.backend.meta.service;

import java.util.regex.Pattern;

/**
 * A stand-in for a Graph call failure that may have named the request URL (a {@code ResourceAccessException}
 * message is {@code I/O error on GET request for "<full url>"}). Keeps the original class name, stack trace and a
 * cause chain, with every query string and credential-looking parameter removed from the messages.
 */
final class ScrubbedCauseException extends RuntimeException {

    private static final String REDACTED = "[redacted]";
    /** From the first '?' of a URL to the end of the URL (whitespace or a quote). */
    private static final Pattern QUERY = Pattern.compile("\\?[^\\s\"'>)]*");
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(access_token|client_secret|fb_exchange_token|ig_exchange_token|code)=[^&\\s\"']+");

    private ScrubbedCauseException(String message, Throwable cause) {
        super(message, cause);
    }

    /** A copy of the throwable whose messages are free of query strings, or null for null. */
    static Throwable of(Throwable original) {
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
