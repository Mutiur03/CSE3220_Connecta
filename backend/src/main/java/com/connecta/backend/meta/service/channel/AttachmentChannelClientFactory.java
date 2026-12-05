package com.connecta.backend.meta.service.channel;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class AttachmentChannelClientFactory {
    private final Map<Channel, AttachmentChannelClient> clients = new EnumMap<>(Channel.class);

    public AttachmentChannelClientFactory(List<AttachmentChannelClient> available) {
        available.forEach(client -> clients.put(client.channel(), client));
    }

    public AttachmentChannelClient forChannel(Channel channel) {
        AttachmentChannelClient client = clients.get(channel);
        if (client == null) {
            throw new ChannelNotConnectedException();
        }
        return client;
    }
}
