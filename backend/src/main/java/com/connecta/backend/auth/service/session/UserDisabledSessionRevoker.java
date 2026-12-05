package com.connecta.backend.auth.service.session;

import com.connecta.backend.user.service.UserDisabledEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserDisabledSessionRevoker {
    private final SessionService sessions;

    @EventListener
    public void onUserDisabled(UserDisabledEvent event) {
        sessions.revokeAll(event.userId());
    }
}
