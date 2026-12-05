package com.connecta.backend.realtime.service;

public interface RealtimeCommand {
    String name();

    Object run(RealtimeGrant grant, CommandArgs args);

    static String subject(RealtimeGrant grant) {
        return grant.userId().toString();
    }
}
