package com.connecta.backend.realtime.service.command;

import com.connecta.backend.realtime.service.session.RealtimeGrant;

public interface RealtimeCommand {
    String name();

    Object run(RealtimeGrant grant, CommandArgs args);

    static String subject(RealtimeGrant grant) {
        return grant.userId().toString();
    }
}
