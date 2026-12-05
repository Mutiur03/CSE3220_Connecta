package com.connecta.backend.inbox.service.assignment;

import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.org.domain.Membership;
import java.util.Optional;

public interface AssignmentStrategy {
    AssignmentMode mode();

    Optional<Membership> choose(Conversation conversation);
}
