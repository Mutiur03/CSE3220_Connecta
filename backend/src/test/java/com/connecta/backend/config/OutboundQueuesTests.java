package com.connecta.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OutboundQueuesTests {

    private final OutboundQueues queues = new OutboundQueues(new OutboundQueueProperties(4, 0, null, null, null, 0));

    @Nested
    class Routing {

        @Test
        void aConversationAlwaysMapsToTheSameShardSoItsRepliesLeaveInOrder() {
            UUID conversation = UUID.randomUUID();

            String first = queues.queueFor(conversation);

            for (int i = 0; i < 50; i++) {
                assertEquals(first, queues.queueFor(conversation));
            }
        }

        @Test
        void everyConversationLandsOnOneOfTheDeclaredShards() {
            Set<String> declared = Set.copyOf(queues.names());

            for (int i = 0; i < 500; i++) {
                assertTrue(declared.contains(queues.queueFor(UUID.randomUUID())));
            }
        }

        @Test
        void differentConversationsSpreadOverAllShards() {
            Set<String> used = new HashSet<>();

            for (int i = 0; i < 500; i++) {
                used.add(queues.queueFor(UUID.randomUUID()));
            }

            assertEquals(4, used.size());
        }

        @Test
        void aNegativeHashStillMapsInsideTheShardRange() {
            UUID negativeHash = new UUID(Long.MIN_VALUE, 1L);

            assertTrue(queues.names().contains(queues.queueFor(negativeHash)));
        }
    }

    @Nested
    class Names {

        @Test
        void oneQueuePerShardNamedByIndex() {
            assertEquals(List.of("outbound.messages.0", "outbound.messages.1", "outbound.messages.2",
                    "outbound.messages.3"), queues.names());
        }

        @Test
        void theShardCountComesFromTheSettings() {
            OutboundQueues two = new OutboundQueues(new OutboundQueueProperties(2, 0, null, null, null, 0));

            assertEquals(List.of("outbound.messages.0", "outbound.messages.1"), two.names());
        }
    }

    @Nested
    class Defaults {

        @Test
        void aBlankSettingFallsBackToASafeDefault() {
            OutboundQueueProperties defaults = OutboundQueueProperties.defaults();

            assertEquals(4, defaults.shards());
            assertEquals(5, defaults.maxAttempts());
            assertEquals(Duration.ofSeconds(30), defaults.retryBackoff());
            assertEquals(Duration.ofSeconds(15), defaults.republishAfter());
            assertEquals(Duration.ofMinutes(2), defaults.sendingTimeout());
            assertEquals(100, defaults.batchSize());
        }

        @Test
        void aNegativeSettingFallsBackToTheDefaultToo() {
            OutboundQueueProperties bad = new OutboundQueueProperties(-1, -1, Duration.ofSeconds(-1), Duration.ZERO,
                    null, -5);

            assertEquals(OutboundQueueProperties.defaults(), bad);
        }
    }
}
