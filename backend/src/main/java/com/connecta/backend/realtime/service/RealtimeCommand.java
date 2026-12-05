package com.connecta.backend.realtime.service;

/**
 * Command: one thing the browser can ask over /ws/inbox, named by {@link #name()} (for example
 * {@code conversation.status}). Each implementation calls the same service as its REST endpoint, with the socket's
 * user as the subject, so membership, role and tenant rules are written once. A new command is a new class; the
 * dispatcher ({@link RealtimeCommandService}) finds it by name and never changes.
 */
public interface RealtimeCommand {

    String name();

    /** Runs for the socket's user and organization; the result is sent back as JSON (null for none). */
    Object run(RealtimeGrant grant, CommandArgs args);

    /** The JWT-style subject the services expect: the user id. */
    static String subject(RealtimeGrant grant) {
        return grant.userId().toString();
    }
}
