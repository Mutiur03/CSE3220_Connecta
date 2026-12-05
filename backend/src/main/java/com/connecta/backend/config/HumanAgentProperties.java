package com.connecta.backend.config;

import com.connecta.backend.inbox.domain.Channel;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.meta.human-agent")
public record HumanAgentProperties(boolean messengerApproved, boolean instagramApproved) {
    public boolean approved(Channel channel) {
        return switch (channel) {
            case MESSENGER -> messengerApproved;
            case INSTAGRAM -> instagramApproved;
        };
    }
}
