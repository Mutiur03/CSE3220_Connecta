package com.connecta.backend.config;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

@Component
public class OutboundQueues {
    public static final String QUEUE_PREFIX = "outbound.messages.";

    private final int shards;

    public OutboundQueues(OutboundQueueProperties properties) {
        this.shards = properties.shards();
    }

    public String queueFor(UUID conversationId) {
        return QUEUE_PREFIX + Math.floorMod(conversationId.hashCode(), shards);
    }

    public List<String> names() {
        return IntStream.range(0, shards).mapToObj(shard -> QUEUE_PREFIX + shard).toList();
    }
}
