package com.connecta.backend.config;

import com.connecta.backend.inbox.domain.Channel;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Whether the Meta app is approved for the Human Agent permission per channel (app.meta.human-agent.*), read from
 * META_HUMAN_AGENT_MESSENGER_APPROVED and META_HUMAN_AGENT_INSTAGRAM_APPROVED. Both default to false: without the
 * approval Meta rejects the HUMAN_AGENT tag, so replies stop after the standard window.
 */
@ConfigurationProperties(prefix = "app.meta.human-agent")
public record HumanAgentProperties(boolean messengerApproved, boolean instagramApproved) {

    public boolean approved(Channel channel) {
        return switch (channel) {
            case MESSENGER -> messengerApproved;
            case INSTAGRAM -> instagramApproved;
        };
    }
}
