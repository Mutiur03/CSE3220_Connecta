package com.connecta.backend.meta.service.graph;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import static com.connecta.backend.inbox.domain.ReplyEligibility.STANDARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.connecta.backend.config.MetaHttpProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.meta.domain.MetaConnectedPage;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.org.domain.Organization;
import com.connecta.backend.support.TestUsers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import com.connecta.backend.meta.service.channel.exception.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.ChannelUnreachableException;
import com.connecta.backend.meta.service.oauth.exception.TokenDecryptionException;
import com.connecta.backend.meta.service.channel.MessengerChannelClient;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;

class GraphMessagingClientTests {
    private static final String KEY = "dGVzdC1vbmx5LW1ldGEtdG9rZW4ta2V5LTAwMDAwMDE=";
    private static final MetaProperties PROPERTIES =
            new MetaProperties("app", "secret", "v27.0", "config", "https://x", KEY);
    private static final MetaHttpProperties SHORT_READ =
            new MetaHttpProperties(Duration.ofSeconds(5), Duration.ofMillis(300));
    private static final MetaHttpProperties LONG_READ =
            new MetaHttpProperties(Duration.ofSeconds(5), Duration.ofSeconds(30));
    private static final long RELEASE_SECONDS = 10;
    private static final String HEAD_END = "\r\n\r\n";

    private final Organization organization = new Organization("Acme", "acme");
    private final Conversation thread = new Conversation(organization, Channel.MESSENGER, "psid-1");
    private final ExecutorService serverThreads = Executors.newCachedThreadPool();
    private MetaConnectedPageRepository pages;
    private TokenCipher cipher;
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        TestUsers.set(organization, "id", UUID.randomUUID());
        pages = mock(MetaConnectedPageRepository.class);
        cipher = new TokenCipher(PROPERTIES);
        MetaConnectedPage page = new MetaConnectedPage(organization, "page-1");
        page.replace("Page", cipher.encrypt("page-token"), null, Instant.EPOCH);
        when(pages.findByOrganizationId(any(UUID.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(page)));
    }

    @AfterEach
    void stopServerThreads() {
        serverThreads.shutdownNow();
    }

    private MessengerChannelClient clientAt(int port, MetaHttpProperties http) {
        JdkClientHttpRequestFactory timed = MetaRestClients.requestFactory(http);
        ClientHttpRequestFactory local = (uri, method) -> timed.createRequest(
                URI.create("http://127.0.0.1:" + port + uri.getRawPath()), method);
        return new MessengerChannelClient(pages, cipher, mock(MetaTokenStore.class), PROPERTIES, RestClient.builder().requestFactory(local), new MessagingMetrics(meters));
    }

    @Nested
    class UnknownOutcome {
        @Test
        void aResponseSlowerThanTheReadTimeoutIsUnknown() throws IOException {
            CountDownLatch received = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(serverThreads);
            server.createContext("/", exchange -> {
                received.countDown();
                awaitQuietly(release);
                exchange.close();
            });
            server.start();
            try {
                MessengerChannelClient client = clientAt(server.getAddress().getPort(), SHORT_READ);

                assertThrows(ChannelDeliveryUnknownException.class, () -> client.send(thread, "hello", STANDARD));
                assertEquals(0, received.getCount(), "the request reached the server");
            } finally {
                release.countDown();
                server.stop(0);
            }
        }

        @Test
        void aConnectionResetAfterTheRequestArrivedIsUnknown() throws IOException {
            try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                CountDownLatch received = new CountDownLatch(1);
                serverThreads.submit(() -> resetAfterHead(listener, received));
                MessengerChannelClient client = clientAt(listener.getLocalPort(), LONG_READ);

                assertThrows(ChannelDeliveryUnknownException.class, () -> client.send(thread, "hello", STANDARD));
                assertEquals(0, received.getCount(), "the request reached the server");
            }
        }

        @Test
        void aSuccessWithAnUnreadableBodyIsUnknown() {
            RestClient.Builder builder = RestClient.builder();
            MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
            server.expect(request -> { }).andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));
            MessengerChannelClient client = new MessengerChannelClient(pages, cipher, mock(MetaTokenStore.class), PROPERTIES, builder, new MessagingMetrics(meters));

            assertThrows(ChannelDeliveryUnknownException.class, () -> client.send(thread, "hello", STANDARD));
            assertEquals(1, MeterCounts.of(meters, "messaging.send", "channel", "messenger", "outcome", "unknown"));
        }

        private static void awaitQuietly(CountDownLatch latch) {
            try {
                latch.await(RELEASE_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private static Void resetAfterHead(ServerSocket listener, CountDownLatch received) throws IOException {
            try (Socket socket = listener.accept()) {
                InputStream in = socket.getInputStream();
                StringBuilder head = new StringBuilder();
                int next;
                while (!head.toString().endsWith(HEAD_END) && (next = in.read()) != -1) {
                    head.append((char) next);
                }
                received.countDown();
                socket.setSoLinger(true, 0);
            }
            return null;
        }
    }

    @Nested
    class CertainFailure {
        @Test
        void aRefusedConnectionIsAnUnreachableMetaSoTheQueueMayTryAgain() throws IOException {
            int closedPort;
            try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                closedPort = probe.getLocalPort();
            }
            MessengerChannelClient client = clientAt(closedPort, LONG_READ);

            assertThrows(ChannelUnreachableException.class, () -> client.send(thread, "hello", STANDARD));
        }
    }

    @Nested
    class RequireSendable {
        private MessengerChannelClient clientWith(MetaConnectedPage page) {
            when(pages.findByOrganizationId(any(UUID.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(page)));
            return clientAt(1, LONG_READ);
        }

        @Test
        void aConnectedPageWithAReadableTokenCanSendAndMetaIsNotCalled() {
            MessengerChannelClient client = clientAt(1, LONG_READ);

            client.requireSendable(thread);
        }

        @Test
        void aPageMetaRejectedTheTokenOfIsRefusedAsTokenExpired() {
            MetaConnectedPage page = new MetaConnectedPage(organization, "page-1");
            page.replace("Page", cipher.encrypt("page-token"), null, Instant.EPOCH);
            ReflectionTestUtils.setField(page, "tokenInvalidAt", Instant.EPOCH);

            assertThrows(ChannelTokenExpiredException.class, () -> clientWith(page).requireSendable(thread));
        }

        @Test
        void aTokenThatCannotBeDecryptedIsRefused() {
            MetaConnectedPage page = new MetaConnectedPage(organization, "page-1");
            page.replace("Page", "not-a-valid-ciphertext", null, Instant.EPOCH);

            assertThrows(TokenDecryptionException.class, () -> clientWith(page).requireSendable(thread));
        }

        @Test
        void anOrganizationWithoutAnAccountIsNotConnected() {
            when(pages.findByOrganizationId(any(UUID.class), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of()));

            assertThrows(ChannelNotConnectedException.class, () -> clientAt(1, LONG_READ).requireSendable(thread));
        }
    }
}
