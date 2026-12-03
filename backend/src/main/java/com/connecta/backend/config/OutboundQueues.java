package com.connecta.backend.config;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

/**
 * The names of the outbound queues and the routing rule (partitioned producer-consumer): a conversation id always
 * maps to the same shard, and each shard has exactly one consumer, so the replies of one conversation are sent in
 * the order they were queued while different conversations still go in parallel.
 */
@Component
public class OutboundQueues {

    public static final String QUEUE_PREFIX = "outbound.messages.";

    private final int shards;

    public OutboundQueues(OutboundQueueProperties properties) {
        this.shards = properties.shards();
    }

    /** The queue that carries this conversation's replies. */
    public String queueFor(UUID conversationId) {
        return QUEUE_PREFIX + Math.floorMod(conversationId.hashCode(), shards);
    }

    /** Every outbound queue, one per shard. */
    public List<String> names() {
        return IntStream.range(0, shards).mapToObj(shard -> QUEUE_PREFIX + shard).toList();
    }
}
