package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.service.ProfileTarget;
import java.util.Optional;

public interface CustomerProfileClient {
    Channel channel();

    Optional<CustomerProfile> fetchProfile(ProfileTarget customer);
}
