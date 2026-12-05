package com.connecta.backend.meta.service.profile;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.service.conversation.ProfileTarget;
import java.util.Optional;

public interface CustomerProfileClient {
    Channel channel();

    Optional<CustomerProfile> fetchProfile(ProfileTarget customer);
}
