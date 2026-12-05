package com.connecta.backend.meta.service.oauth;

import com.connecta.backend.inbox.domain.Channel;
import java.util.UUID;

public record ChannelConnectedEvent(Channel channel, UUID accountId) {
}
