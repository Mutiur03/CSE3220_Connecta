package com.connecta.backend.meta.service.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.connecta.backend.meta.service.oauth.InstagramOAuthClient;
import com.connecta.backend.meta.service.oauth.exception.MetaAuthorizationFailedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class InstagramWebhookSubscriberTests {
    private final InstagramOAuthClient client = mock(InstagramOAuthClient.class);
    private final InstagramWebhookSubscriber subscriber = new InstagramWebhookSubscriber(client);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(InstagramWebhookSubscriber.class);

    @BeforeEach
    void attachAppender() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(logs);
    }

    @Test
    void subscribesTheAccountWithItsToken() {
        assertTrue(subscriber.subscribe("17841", "ig-token"));

        verify(client).subscribeToWebhooks("17841", "ig-token");
    }

    @Test
    void aMetaFailureIsReportedAndLoggedAtWarnWithTheAccountAndReasonButNeverTheToken() {
        doThrow(new MetaAuthorizationFailedException("Instagram request failed"))
                .when(client).subscribeToWebhooks("17841", "ig-token");

        assertFalse(subscriber.subscribe("17841", "ig-token"));

        ILoggingEvent line = logs.list.get(0);
        assertEquals(Level.WARN, line.getLevel());
        assertEquals("Instagram account 17841 is not subscribed to webhooks: Instagram request failed",
                line.getFormattedMessage());
        assertFalse(line.getFormattedMessage().contains("ig-token"));
    }
}
