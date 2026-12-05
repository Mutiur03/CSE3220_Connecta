package com.connecta.backend.meta.service.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.InstagramProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.config.MetaWebhookProperties;
import com.connecta.backend.meta.domain.MetaWebhookEvent;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.repository.MetaWebhookEventRepository;
import com.connecta.backend.meta.service.webhook.exception.InvalidWebhookSignatureException;
import com.connecta.backend.meta.service.webhook.exception.MalformedWebhookException;
import com.connecta.backend.meta.service.webhook.exception.WebhookVerificationFailedException;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.ObjectMapper;

class WebhookIntakeServiceTests {
    private static final String PAGE_SECRET = "page-app-secret";
    private static final String INSTAGRAM_SECRET = "instagram-app-secret";
    private static final String VERIFY_TOKEN = "expected-verify-token";
    private static final String PAGE_BODY = "{\"object\":\"page\",\"entry\":[{\"id\":\"1\"}]}";
    private static final String INSTAGRAM_BODY = "{\"object\":\"instagram\",\"entry\":[{\"id\":\"2\"}]}";

    private static final UUID STORED_ID = UUID.fromString("00000000-0000-0000-0000-0000000000e1");

    private MetaWebhookEventRepository events;
    private ApplicationEventPublisher publisher;
    private WebhookIntakeService service;
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        events = mock(MetaWebhookEventRepository.class);
        publisher = mock(ApplicationEventPublisher.class);
        when(events.save(any(MetaWebhookEvent.class))).thenAnswer(call -> {
            MetaWebhookEvent event = call.getArgument(0);
            TestUsers.set(event, "id", STORED_ID);
            return event;
        });
        WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(
                new MetaProperties("app", PAGE_SECRET, null, "config", "https://api.example.com", "unused"),
                new InstagramProperties("ig-app", INSTAGRAM_SECRET));
        service = new WebhookIntakeService(verifier, new MetaWebhookProperties(VERIFY_TOKEN), events,
                new ObjectMapper(), TestClock.FIXED, meters, publisher);
    }

    private static String sign(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private double delivered(String result) {
        return meters.counter(WebhookIntakeService.DELIVERIES_METER, "result", result).count();
    }

    @Nested
    class Receive {
        @Test
        void storesAVerifiedPageEventAsReceived() {
            service.receive(PAGE_BODY, sign(PAGE_SECRET, PAGE_BODY));

            ArgumentCaptor<MetaWebhookEvent> captor = ArgumentCaptor.forClass(MetaWebhookEvent.class);
            verify(events).save(captor.capture());
            assertEquals(WebhookObject.PAGE, captor.getValue().getObject());
            assertEquals(PAGE_BODY, captor.getValue().getPayload());
            assertEquals(TestClock.NOW, captor.getValue().getReceivedAt());
        }

        @Test
        void announcesTheStoredEventSoThePublishWaitsForTheCommit() {
            service.receive(PAGE_BODY, sign(PAGE_SECRET, PAGE_BODY));

            verify(publisher).publishEvent(new WebhookEventStored(STORED_ID));
        }

        @Test
        void aRejectedDeliveryAnnouncesNothing() {
            assertThrows(InvalidWebhookSignatureException.class, () -> service.receive(PAGE_BODY, null));

            verify(publisher, never()).publishEvent(any(Object.class));
        }

        @Test
        void storesAVerifiedInstagramEvent() {
            service.receive(INSTAGRAM_BODY, sign(INSTAGRAM_SECRET, INSTAGRAM_BODY));

            ArgumentCaptor<MetaWebhookEvent> captor = ArgumentCaptor.forClass(MetaWebhookEvent.class);
            verify(events).save(captor.capture());
            assertEquals(WebhookObject.INSTAGRAM, captor.getValue().getObject());
        }

        @Test
        void aBadSignatureStoresNothing() {
            assertThrows(InvalidWebhookSignatureException.class,
                    () -> service.receive(PAGE_BODY, sign(INSTAGRAM_SECRET, PAGE_BODY)));

            verify(events, never()).save(any());
        }

        @Test
        void aMissingSignatureStoresNothing() {
            assertThrows(InvalidWebhookSignatureException.class, () -> service.receive(PAGE_BODY, null));

            verify(events, never()).save(any());
        }

        @Test
        void aBodyThatIsNotJsonIsRejectedAndStoresNothing() {
            assertThrows(MalformedWebhookException.class,
                    () -> service.receive("not json", sign(PAGE_SECRET, "not json")));

            verify(events, never()).save(any());
        }

        @Test
        void aJsonArrayIsNotAWebhookAndIsRejected() {
            assertThrows(MalformedWebhookException.class, () -> service.receive("[1,2]", null));
        }

        @Test
        void aVerifiedDeliveryIsCountedAsAccepted() {
            service.receive(PAGE_BODY, sign(PAGE_SECRET, PAGE_BODY));

            assertEquals(1.0, delivered("accepted"));
            assertEquals(0.0, delivered("rejected"));
        }

        @Test
        void aBadSignatureIsCountedAsRejected() {
            assertThrows(InvalidWebhookSignatureException.class, () -> service.receive(PAGE_BODY, null));

            assertEquals(1.0, delivered("rejected"));
            assertEquals(0.0, delivered("accepted"));
        }

        @Test
        void aBodyThatIsNotJsonIsCountedAsRejected() {
            assertThrows(MalformedWebhookException.class, () -> service.receive("not json", null));

            assertEquals(1.0, delivered("rejected"));
        }

        @Test
        void otherProductsAreAcknowledgedWithoutBeingStored() {
            service.receive("{\"object\":\"whatsapp_business_account\"}", null);

            verify(events, never()).save(any());
        }
    }

    @Nested
    class ConfirmSubscription {
        @Test
        void returnsTheChallengeWhenTheTokenMatches() {
            assertEquals("12345", service.confirmSubscription("subscribe", VERIFY_TOKEN, "12345"));
        }

        @Test
        void aWrongTokenIsRefused() {
            assertThrows(WebhookVerificationFailedException.class,
                    () -> service.confirmSubscription("subscribe", "wrong", "12345"));
        }

        @Test
        void aWrongModeIsRefused() {
            assertThrows(WebhookVerificationFailedException.class,
                    () -> service.confirmSubscription("unsubscribe", VERIFY_TOKEN, "12345"));
        }

        @Test
        void noConfiguredTokenRefusesEverySubscription() {
            WebhookIntakeService unconfigured = new WebhookIntakeService(
                    new WebhookSignatureVerifier(
                            new MetaProperties("", "", null, "", "", "unused"), new InstagramProperties("", "")),
                    new MetaWebhookProperties(""), events, new ObjectMapper(), TestClock.FIXED,
                    meters, publisher);

            assertThrows(WebhookVerificationFailedException.class,
                    () -> unconfigured.confirmSubscription("subscribe", "", "12345"));
        }
    }
}
