package com.connecta.backend.meta.service.history;

import com.connecta.backend.common.service.InMemoryLocks;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.HistoryImportProperties;
import com.connecta.backend.config.MetaRateLimitProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.service.inbound.HistoryImportedEvent;
import com.connecta.backend.inbox.service.inbound.HistoryMessageOutcome;
import com.connecta.backend.inbox.service.inbound.IncomingMessageService;
import com.connecta.backend.inbox.service.conversation.ParticipantNameService;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.domain.HistoryImportFailure;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.webhook.NormalizedMessage.Direction;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import com.connecta.backend.meta.service.history.exception.HistoryImportInProgressException;
import com.connecta.backend.meta.service.history.exception.HistoryPermissionException;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.history.exception.HistoryFetchException;
import com.connecta.backend.meta.service.webhook.NormalizedMessage;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import com.connecta.backend.meta.service.graph.MeterCounts;

class HistoryImportServiceTests {
    private final InMemoryLocks locks = new InMemoryLocks();

    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final Duration BUDGET = Duration.ofMinutes(2);

    private final UUID organizationId = UUID.randomUUID();
    private final UUID pageRowId = UUID.randomUUID();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private HistoryAccountStore store;
    private MetaTokenStore tokens;
    private ConversationHistoryClient client;
    private IncomingMessageService inbox;
    private ParticipantNameService names;
    private ApplicationEventPublisher publisher;
    private TokenCipher cipher;
    private MetaConnectedPage page;
    private HistorySource source;
    private GraphRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        store = mock(HistoryAccountStore.class);
        rateLimiter = new GraphRateLimiter(MetaRateLimitProperties.defaults(), TestClock.FIXED, () -> 0.5, new MessagingMetrics(meters));
        tokens = mock(MetaTokenStore.class);
        client = mock(ConversationHistoryClient.class);
        inbox = mock(IncomingMessageService.class);
        names = mock(ParticipantNameService.class);
        publisher = mock(ApplicationEventPublisher.class);
        cipher = new TokenCipher(new MetaProperties("a", "s", "v27.0", "c", "https://x", KEY));
        Organization acme = new Organization("Acme", "acme");
        TestUsers.set(acme, "id", organizationId);
        page = new MetaConnectedPage(acme, "page-1");
        source = new HistorySource(page, pageRowId, Channel.MESSENGER, organizationId, "page-1",
                cipher.encrypt("page-token"));
        when(store.find(Channel.MESSENGER, pageRowId)).thenReturn(Optional.of(source));
        when(client.channel()).thenReturn(Channel.MESSENGER);
    }

    private HistoryImportService service(HistoryImportProperties limits) {
        return new HistoryImportService(store, tokens, new ConversationHistoryClientFactory(List.of(client)), cipher, inbox,
                names, publisher, limits, TestClock.FIXED, rateLimiter, new MessagingMetrics(meters), locks);
    }

    private static HistoryImportProperties limits(int conversations, int messages) {
        return new HistoryImportProperties(true, conversations, 50, messages, 25, Duration.ofSeconds(5), 1, 10, 200);
    }

    private static NormalizedMessage message(String id, String peer) {
        return new NormalizedMessage(WebhookObject.PAGE, id, peer, Direction.INBOUND, "hi " + id,
                Instant.parse("2026-11-20T10:00:00Z"), List.of());
    }

    private static HistoryConversation conversation(String peer, String name, boolean more, String... ids) {
        List<NormalizedMessage> messages = new ArrayList<>();
        for (String id : ids) {
            messages.add(message(id, peer));
        }
        return new HistoryConversation(peer, name, messages, more);
    }

    private void history(HistoryConversation... conversations) {
        when(client.conversations(eq("page-1"), eq("page-token"), any())).thenReturn(List.of(conversations).iterator());
    }

    @Nested
    class Importing {
        @Test
        void storesEveryMessageOldestFirstThroughTheInboxAndCountsThem() {
            history(conversation("c1", "Rina", false, "m1", "m2"), conversation("c2", "Karim", false, "m3"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(new HistoryImportResult(2, 3, 0, 0, false), result);
            InOrder order = inOrder(inbox);
            order.verify(inbox).importHistorical(eq(page), eq(message("m1", "c1")));
            order.verify(inbox).importHistorical(eq(page), eq(message("m2", "c1")));
            order.verify(inbox).importHistorical(eq(page), eq(message("m3", "c2")));
        }

        @Test
        void aMessageTheWebhookStoredAtTheSameMomentIsStoredAgainAndTheImportCompletes() {
            history(conversation("c1", "Rina", false, "m1", "m2"));
            when(inbox.importHistorical(any(), eq(message("m1", "c1"))))
                    .thenThrow(new DataIntegrityViolationException("duplicate key"))
                    .thenReturn(HistoryMessageOutcome.UNCHANGED);
            when(inbox.importHistorical(any(), eq(message("m2", "c1")))).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(new HistoryImportResult(1, 1, 0, 1, false), result);
            verify(inbox, times(2)).importHistorical(any(), eq(message("m1", "c1")));
            verify(store).markImported(Channel.MESSENGER, pageRowId, TestClock.NOW);
        }

        @Test
        void aSecondViolationOnTheSameMessageStopsTheImport() {
            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any()))
                    .thenThrow(new DataIntegrityViolationException("duplicate key"));

            HistoryImportService service = service(limits(50, 1000));

            assertThrows(DataIntegrityViolationException.class,
                    () -> service.importHistory(Channel.MESSENGER, pageRowId));
            verify(store, never()).markImported(any(), any(), any());
        }

        @Test
        void usesTheDecryptedTokenAndNeverTheStoredCiphertext() {
            history();
            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            verify(client).conversations(eq("page-1"), eq("page-token"), any());
        }

        @Test
        void aMessageTheOrganizationAlreadyHasIsSkipped() {
            history(conversation("c1", "Rina", false, "m1", "m2"));
            when(inbox.importHistorical(any(), eq(message("m1", "c1")))).thenReturn(HistoryMessageOutcome.UNCHANGED);
            when(inbox.importHistorical(any(), eq(message("m2", "c1")))).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(1, result.messagesInserted());
            assertEquals(1, result.messagesUnchanged());
        }

        @Test
        void countsInsertedUpdatedAndUnchangedMessagesSeparately() {
            history(conversation("c1", "Rina", false, "m1", "m2", "m3"));
            when(inbox.importHistorical(any(), eq(message("m1", "c1")))).thenReturn(HistoryMessageOutcome.UPDATED);
            when(inbox.importHistorical(any(), eq(message("m2", "c1")))).thenReturn(HistoryMessageOutcome.UNCHANGED);
            when(inbox.importHistorical(any(), eq(message("m3", "c1")))).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(new HistoryImportResult(1, 1, 1, 1, false), result);
            verify(publisher).publishEvent(new HistoryImportedEvent(organizationId));
        }

        @Test
        void aRepeatRunStoresNothingNewButStillAnnouncesSoPicturesGetRefreshed() {
            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.UNCHANGED);

            HistoryImportResult result = service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(new HistoryImportResult(1, 0, 0, 1, false), result);
            verify(publisher).publishEvent(new HistoryImportedEvent(organizationId));
        }

        @Test
        void fillsTheCustomerNameThroughTheNameService() {
            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            verify(names).nameIfAbsent(organizationId, Channel.MESSENGER, "c1", "Rina");
        }

        @Test
        void anUnknownAccountImportsNothing() {
            assertTrue(service(limits(50, 1000)).importHistory(Channel.MESSENGER, UUID.randomUUID()).isEmpty());
            verify(inbox, never()).importHistorical(any(), any());
        }
    }

    @Nested
    class Limits {
        @Test
        void stopsAtTheConversationCapAndReportsTruncated() {
            history(conversation("c1", null, false, "m1"), conversation("c2", null, false, "m2"),
                    conversation("c3", null, false, "m3"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(2, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(2, result.conversations());
            assertTrue(result.truncated());
            verify(inbox, never()).importHistorical(any(), eq(message("m3", "c3")));
        }

        @Test
        void stopsAtTheTotalMessageCapMidConversation() {
            history(conversation("c1", null, false, "m1", "m2", "m3"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 2)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(2, result.messagesInserted());
            assertTrue(result.truncated());
        }

        @Test
        void moreMessagesThanThePerConversationLimitIsTruncated() {
            history(conversation("c1", null, true, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            assertTrue(service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow().truncated());
        }

        @Test
        void byDefaultEveryConversationIsImportedAndNothingIsTruncated() {
            history(IntStream.range(0, 120)
                    .mapToObj(i -> conversation("c" + i, null, false, "m" + i))
                    .toArray(HistoryConversation[]::new));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(HistoryImportProperties.defaults())
                    .importHistory(Channel.MESSENGER, pageRowId).orElseThrow();

            assertEquals(120, result.conversations());
            assertEquals(120, result.messagesInserted());
            assertFalse(result.truncated());
        }

        @Test
        void aLongConversationDoesNotStopTheOtherConversations() {
            history(conversation("c1", null, true, "m1"), conversation("c2", null, false, "m2"),
                    conversation("c3", null, false, "m3"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId)
                    .orElseThrow();

            assertEquals(3, result.conversations());
            assertEquals(3, result.messagesInserted());
            assertTrue(result.truncated());
        }

        @Test
        void aTruncatedImportIsStillMarkedImported() {
            history(conversation("c1", null, true, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            verify(store).markImported(Channel.MESSENGER, pageRowId, TestClock.FIXED.instant());
        }
    }

    @Nested
    class Announcing {
        @Test
        void publishesOneSummaryEventNotOnePerMessage() {
            history(conversation("c1", null, false, "m1", "m2", "m3"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            verify(publisher, times(1)).publishEvent(new HistoryImportedEvent(organizationId));
        }

        @Test
        void marksTheAccountImportedAfterASuccessfulRun() {
            history(conversation("c1", null, false, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            verify(store).markImported(Channel.MESSENGER, pageRowId, TestClock.FIXED.instant());
        }
    }

    @Nested
    class Failing {
        @Test
        void aMetaFailureMidWayKeepsWhatWasStoredAndLeavesTheAccountUnmarked() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenReturn(failingAfterOne());
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(inbox).importHistorical(any(), eq(message("m1", "c1")));
            verify(store, never()).markImported(any(), any(), any());
            verify(publisher).publishEvent(new HistoryImportedEvent(organizationId));
        }

        @Test
        void aFailureAfterAnUpdateStillRefreshesTheInbox() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenReturn(failingAfterOne());
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.UPDATED);

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(publisher).publishEvent(new HistoryImportedEvent(organizationId));
        }

        @Test
        void aFailureThatChangedNothingRefreshesNothing() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenReturn(failingAfterOne());
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.UNCHANGED);

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(publisher, never()).publishEvent(any(Object.class));
        }

        private Iterator<HistoryConversation> failingAfterOne() {
            return new Iterator<>() {
                private int calls;

                @Override
                public boolean hasNext() {
                    if (calls == 1) {
                        throw new HistoryFetchException("boom");
                    }
                    return true;
                }

                @Override
                public HistoryConversation next() {
                    calls++;
                    return conversation("c1", null, false, "m1");
                }
            };
        }

        @Test
        void aPermissionFailureIsRecordedAsPermission() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryPermissionException());

            assertThrows(HistoryPermissionException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(store).markFailed(Channel.MESSENGER, pageRowId, HistoryImportFailure.PERMISSION,
                    TestClock.FIXED.instant());
        }

        @Test
        void aPermissionFailureMarksTheTokenItUsedInvalid() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryPermissionException());

            assertThrows(HistoryPermissionException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(tokens).markTokenInvalid(Channel.MESSENGER, pageRowId, source.encryptedToken());
        }

        @Test
        void aPermissionFailureDuringTheSyncMarksTheTokenInvalidToo() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryPermissionException());

            assertThrows(HistoryPermissionException.class, () -> service(limits(50, 1000))
                    .syncRecent(Channel.MESSENGER, pageRowId, HistoryBounds.of(limits(50, 1000)), BUDGET));

            verify(tokens).markTokenInvalid(Channel.MESSENGER, pageRowId, source.encryptedToken());
            verify(store, never()).markSynced(any(), any(), any());
        }

        @Test
        void aFetchFailureLeavesTheTokenValid() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryFetchException("x"));

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(tokens, never()).markTokenInvalid(any(), any(), any());
        }

        @Test
        void aFetchFailureIsRecordedAsFetch() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryFetchException("x"));

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(store).markFailed(Channel.MESSENGER, pageRowId, HistoryImportFailure.FETCH,
                    TestClock.FIXED.instant());
        }

        @Test
        void aSuccessfulRunRecordsNoFailure() {
            history();

            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            verify(store, never()).markFailed(any(), any(), any(), any());
        }

        @Test
        void aSecondImportOfTheSameAccountWhileOneRunsIsRefused() {
            HistoryImportService service = service(limits(50, 1000));
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenAnswer(call -> {
                assertThrows(HistoryImportInProgressException.class,
                        () -> service.importHistory(Channel.MESSENGER, pageRowId));
                return List.<HistoryConversation>of().iterator();
            });

            service.importHistory(Channel.MESSENGER, pageRowId);

            assertFalse(service.importHistory(Channel.MESSENGER, pageRowId).isEmpty());
        }

        @Test
        void theGuardIsReleasedAfterAFailure() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryFetchException("x"));
            HistoryImportService service = service(limits(50, 1000));

            assertThrows(HistoryFetchException.class, () -> service.importHistory(Channel.MESSENGER, pageRowId));
            assertThrows(HistoryFetchException.class, () -> service.importHistory(Channel.MESSENGER, pageRowId));
        }
    }
    @Nested
    class SyncingRecent {
        private final HistoryBounds small = new HistoryBounds(1, 2, 2);

        @Test
        void readsWithTheGivenBoundsStopsAtThemAndRecordsTheSyncTime() {
            history(conversation("c1", "Rina", false, "m1"), conversation("c2", "Karim", false, "m2"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);

            HistoryImportResult result = service(limits(50, 1000)).syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET)
                    .orElseThrow();

            assertEquals(new HistoryImportResult(1, 1, 0, 0, true), result);
            verify(client).conversations("page-1", "page-token", small);
            verify(store).markSynced(Channel.MESSENGER, pageRowId, TestClock.FIXED.instant());
        }

        @Test
        void neverMarksTheAccountImportedOrFailed() {
            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.UNCHANGED);

            service(limits(50, 1000)).syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET);

            verify(store, never()).markImported(any(), any(), any());
            verify(store, never()).markFailed(any(), any(), any(), any());
        }

        @Test
        void aFailureLeavesTheSyncTimeAndTheImportStateAlone() {
            when(client.conversations(eq("page-1"), eq("page-token"), any()))
                    .thenThrow(new HistoryFetchException("x"));

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET));

            verify(store, never()).markSynced(any(), any(), any());
            verify(store, never()).markFailed(any(), any(), any(), any());
        }

        @Test
        void announcesOnlyWhenItStoredSomething() {
            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.UNCHANGED);
            service(limits(50, 1000)).syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET);
            verify(publisher, never()).publishEvent(any(Object.class));

            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any())).thenReturn(HistoryMessageOutcome.INSERTED);
            service(limits(50, 1000)).syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET);
            verify(publisher).publishEvent(new HistoryImportedEvent(organizationId));
        }

        @Test
        void isSkippedWhileAnImportOfTheSameAccountRuns() {
            HistoryImportService service = service(limits(50, 1000));
            history(conversation("c1", "Rina", false, "m1"));
            when(inbox.importHistorical(any(), any())).thenAnswer(call -> {
                assertThrows(HistoryImportInProgressException.class,
                        () -> service.syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET));
                return HistoryMessageOutcome.INSERTED;
            });

            service.importHistory(Channel.MESSENGER, pageRowId);

            verify(inbox).importHistorical(any(), any());
        }
    }

    @Nested
    class RateLimits {
        private final HistoryBounds small = new HistoryBounds(5, 2, 10);

        @Test
        void aThrottleDuringTheReadBacksTheAccountOffSoTheNextReadSendsNoRequest() {
            when(client.conversations(eq("page-1"), eq("page-token"), any()))
                    .thenThrow(new GraphThrottledException(GraphThrottledException.Scope.ACCOUNT, Duration.ofMinutes(5)));
            HistoryImportService service = service(limits(50, 1000));

            assertThrows(GraphThrottledException.class,
                    () -> service.syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET));
            assertThrows(GraphThrottledException.class,
                    () -> service.syncRecent(Channel.MESSENGER, pageRowId, small, BUDGET));

            verify(client).conversations(eq("page-1"), eq("page-token"), any());
            verify(store, never()).markSynced(any(), any(), any());
        }

        @Test
        void anAppBackOffStopsEveryAccountBeforeAnyRead() {
            rateLimiter.record(UUID.randomUUID(),
                    new GraphThrottledException(GraphThrottledException.Scope.APP, Duration.ofMinutes(5)));

            GraphThrottledException e = assertThrows(GraphThrottledException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            assertEquals(GraphThrottledException.Scope.APP, e.scope());
            verify(client, never()).conversations(any(), any(), any());
            verify(store, never()).markFailed(any(), any(), any(), any());
        }

        @Test
        void aThrottledFullImportIsRecordedAsAFetchFailureAndRetriedLater() {
            when(client.conversations(eq("page-1"), eq("page-token"), any()))
                    .thenThrow(new GraphThrottledException(GraphThrottledException.Scope.ACCOUNT, null));

            assertThrows(GraphThrottledException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            verify(store).markFailed(Channel.MESSENGER, pageRowId, HistoryImportFailure.FETCH,
                    TestClock.FIXED.instant());
            verify(store, never()).markImported(any(), any(), any());
        }

        @Test
        void aSpentTimeBudgetStopsTheSyncBeforeTheNextConversation() {
            history(conversation("c1", "Rina", false, "m1"), conversation("c2", "Karim", false, "m2"));

            HistoryImportResult result = service(limits(50, 1000))
                    .syncRecent(Channel.MESSENGER, pageRowId, small, Duration.ZERO).orElseThrow();

            assertEquals(new HistoryImportResult(0, 0, 0, 0, true), result);
            verify(inbox, never()).importHistorical(any(), any());
        }
    }

    @Nested
    class Meters {
        private double imports(String kind, String result) {
            return MeterCounts.of(meters, "meta.history.import", "kind", kind, "result", result);
        }

        @Test
        void aCompletedFullImportAndASyncAreCountedByKindWithTheirDurations() {
            history();
            HistoryImportService service = service(limits(50, 1000));

            service.importHistory(Channel.MESSENGER, pageRowId);
            service.syncRecent(Channel.MESSENGER, pageRowId, new HistoryBounds(5, 2, 10), BUDGET);

            assertEquals(1, imports("full", "completed"));
            assertEquals(1, imports("sync", "completed"));
            assertEquals(1, meters.get("meta.history.import.duration").tag("kind", "full").timer().count());
            assertEquals(1, meters.get("meta.history.import.duration").tag("kind", "sync").timer().count());
        }

        @Test
        void eachFailureKindHasItsOwnBoundedResult() {
            when(client.conversations(eq("page-1"), eq("page-token"), any()))
                    .thenThrow(new GraphThrottledException(GraphThrottledException.Scope.ACCOUNT, null))
                    .thenThrow(new HistoryPermissionException())
                    .thenThrow(new HistoryFetchException("down for page-token"));
            HistoryImportService service = service(limits(50, 1000));

            assertThrows(GraphThrottledException.class, () -> service.importHistory(Channel.MESSENGER, pageRowId));
            rateLimiter.recordSuccess(pageRowId);
            assertThrows(HistoryPermissionException.class, () -> service.importHistory(Channel.MESSENGER, pageRowId));
            assertThrows(HistoryFetchException.class, () -> service.importHistory(Channel.MESSENGER, pageRowId));

            assertEquals(1, imports("full", "throttled"));
            assertEquals(1, imports("full", "permission"));
            assertEquals(1, imports("full", "failed"));
        }

        @Test
        void anUnknownAccountIsCountedMissing() {
            when(store.find(Channel.MESSENGER, pageRowId)).thenReturn(Optional.empty());

            service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId);

            assertEquals(1, imports("full", "missing"));
        }
    }

    @Nested
    class AcrossInstances {
        @Test
        void aSecondInstanceRefusesAnAccountThatTheFirstIsImporting() {
            HistoryImportService first = service(limits(50, 1000));
            HistoryImportService second = service(limits(50, 1000));
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenAnswer(call -> {
                assertThrows(HistoryImportInProgressException.class,
                        () -> second.importHistory(Channel.MESSENGER, pageRowId));
                assertThrows(HistoryImportInProgressException.class,
                        () -> second.syncRecent(Channel.MESSENGER, pageRowId, HistoryBounds.of(limits(50, 1000)),
                                Duration.ofSeconds(5)));
                return List.<HistoryConversation>of().iterator();
            });

            first.importHistory(Channel.MESSENGER, pageRowId);

            assertFalse(second.importHistory(Channel.MESSENGER, pageRowId).isEmpty());
        }

        @Test
        void anotherAccountBeingImportedElsewhereDoesNotBlockThisOne() {
            locks.holdElsewhere(HistoryImportService.LOCK_PREFIX + UUID.randomUUID());
            when(client.conversations(eq("page-1"), eq("page-token"), any()))
                    .thenReturn(List.<HistoryConversation>of().iterator());

            assertFalse(service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId).isEmpty());
        }

        @Test
        void theLockIsReleasedAfterAFailure() {
            when(client.conversations(eq("page-1"), eq("page-token"), any())).thenThrow(new HistoryFetchException("x"));

            assertThrows(HistoryFetchException.class,
                    () -> service(limits(50, 1000)).importHistory(Channel.MESSENGER, pageRowId));

            org.junit.jupiter.api.Assertions.assertFalse(locks.isHeld(HistoryImportService.LOCK_PREFIX + pageRowId));
        }
    }
}
