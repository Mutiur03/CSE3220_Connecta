package com.connecta.backend.meta.service.graph;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.meta.service.channel.AttachmentChannelClient;
import com.connecta.backend.meta.service.channel.ChannelClient;
import com.connecta.backend.meta.service.channel.exception.ChannelDeliveryUnknownException;
import com.connecta.backend.meta.service.channel.exception.ChannelNotConnectedException;
import com.connecta.backend.meta.service.channel.exception.ChannelSendFailedException;
import com.connecta.backend.meta.service.channel.exception.ChannelThrottledException;
import com.connecta.backend.meta.service.channel.exception.ChannelTokenExpiredException;
import com.connecta.backend.meta.service.channel.exception.ChannelUnreachableException;
import com.connecta.backend.meta.service.channel.exception.MessagingWindowClosedException;
import com.connecta.backend.meta.service.channel.exception.UnsupportedAttachmentException;
import com.connecta.backend.meta.service.history.exception.ConversationNotLinkedException;
import com.connecta.backend.meta.service.oauth.MetaTokenStore;
import com.connecta.backend.meta.service.oauth.TokenCipher;
import com.connecta.backend.meta.service.webhook.MessagingMetrics;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
public abstract class GraphMessagingClient implements ChannelClient, AttachmentChannelClient {
    private static final Set<Integer> WINDOW_CLOSED_CODES = Set.of(10, 551);

    private static final String MESSAGING_TYPE = "messaging_type";
    private static final String MESSAGING_TYPE_RESPONSE = "RESPONSE";
    private static final String MESSAGING_TYPE_TAG = "MESSAGE_TAG";
    private static final String TAG = "tag";
    private static final String TAG_HUMAN_AGENT = "HUMAN_AGENT";

    private final TokenCipher cipher;
    private final MetaTokenStore tokens;
    private final MessagingMetrics metrics;

    protected GraphMessagingClient(TokenCipher cipher, MetaTokenStore tokens, MessagingMetrics metrics) {
        this.cipher = cipher;
        this.tokens = tokens;
        this.metrics = metrics;
    }

    protected abstract ConnectionToken connectionOf(Conversation conversation);

    protected abstract RestClient.RequestBodySpec messagesRequest(String accessToken);

    @Override
    public final void requireSendable(Conversation conversation) {
        ConnectionToken connection = connectionOf(conversation);
        cipher.decrypt(connection.encryptedToken());
        if (!connection.valid()) {
            throw new ChannelTokenExpiredException();
        }
    }

    @Override
    public final String send(Conversation conversation, String text, ReplyEligibility eligibility) {
        Map<String, Object> body = message(conversation, Map.of("text", text), eligibility);
        return post(conversation, body);
    }

    @Override
    public final String sendAttachment(Conversation conversation, AttachmentKind kind, String url,
            ReplyEligibility eligibility) {
        if (!supports(kind)) {
            throw new UnsupportedAttachmentException();
        }
        Map<String, Object> attachment = Map.of("type", graphType(kind),
                "payload", Map.of("url", url));
        Map<String, Object> body = message(conversation, Map.of("attachment", attachment), eligibility);
        return post(conversation, body);
    }

    private static Map<String, Object> message(Conversation conversation, Map<String, Object> message,
            ReplyEligibility eligibility) {
        Map<String, Object> recipient = Map.of("id", conversation.getExternalThreadId());
        return switch (eligibility) {
            case STANDARD -> Map.of("recipient", recipient, "message", message,
                    MESSAGING_TYPE, MESSAGING_TYPE_RESPONSE);
            case HUMAN_AGENT -> Map.of("recipient", recipient, "message", message,
                    MESSAGING_TYPE, MESSAGING_TYPE_TAG, TAG, TAG_HUMAN_AGENT);
            case CLOSED, NO_CUSTOMER_MESSAGE -> throw new MessagingWindowClosedException();
        };
    }

    private static String graphType(AttachmentKind kind) {
        return switch (kind) {
            case IMAGE -> "image";
            case VIDEO -> "video";
            case AUDIO -> "audio";
            case FILE -> "file";
            case LINK -> throw new UnsupportedAttachmentException();
        };
    }

    public static <T> T onlyAccount(List<T> organizationAccounts) {
        if (organizationAccounts.isEmpty()) {
            throw new ChannelNotConnectedException();
        }
        if (organizationAccounts.size() > 1) {
            throw new ConversationNotLinkedException();
        }
        return organizationAccounts.get(0);
    }

    private String post(Conversation conversation, Map<String, Object> body) {
        ConnectionToken connection = connectionOf(conversation);
        String token = cipher.decrypt(connection.encryptedToken());
        try {
            String messageId = post(messagesRequest(token), body);
            metrics.send(channel(), MessagingMetrics.SendOutcome.SENT);
            return messageId;
        } catch (ChannelTokenExpiredException expired) {
            metrics.send(channel(), MessagingMetrics.SendOutcome.TOKEN_REJECTED);
            markInvalid(connection, expired);
            throw expired;
        } catch (RuntimeException failed) {
            metrics.send(channel(), MessagingMetrics.SendOutcome.of(failed));
            throw failed;
        }
    }

    private void markInvalid(ConnectionToken connection, ChannelTokenExpiredException expired) {
        try {
            tokens.markTokenInvalid(channel(), connection.id(), connection.encryptedToken());
        } catch (RuntimeException e) {
            log.warn("Could not mark {} connection {} invalid: {}", channel(), connection.id(),
                    e.getClass().getSimpleName());
            expired.addSuppressed(e);
        }
    }

    private String post(RestClient.RequestBodySpec request, Map<String, Object> body) {
        SendResponse response;
        try {
            response = request.contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(body).retrieve().body(SendResponse.class);
        } catch (RestClientResponseException e) {
            throw mapError(e);
        } catch (ResourceAccessException e) {
            throw mapIoError(e);
        } catch (RestClientException e) {
            log.warn("Meta send outcome unknown, the response could not be read: {}", e.getClass().getSimpleName());
            throw new ChannelDeliveryUnknownException(GraphAuth.scrubbed(e));
        }
        if (response == null || response.messageId() == null || response.messageId().isBlank()) {
            throw new ChannelSendFailedException("Meta returned no message id");
        }
        return response.messageId();
    }

    private static RuntimeException mapIoError(ResourceAccessException e) {
        Throwable cause = e.getCause();
        if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException
                || cause instanceof UnknownHostException) {
            log.warn("Meta send failed, no connection: {}", cause.getClass().getSimpleName());
            return new ChannelUnreachableException(GraphAuth.scrubbed(e));
        }
        log.warn("Meta send outcome unknown: {}", cause == null ? "none" : cause.getClass().getSimpleName());
        return new ChannelDeliveryUnknownException(GraphAuth.scrubbed(e));
    }

    private static RuntimeException mapError(RestClientResponseException e) {
        Integer code = GraphErrors.code(e);
        log.warn("Meta send rejected: status {}, graph code {}", e.getStatusCode().value(), code);
        if (code != null && WINDOW_CLOSED_CODES.contains(code)) {
            return new MessagingWindowClosedException();
        }
        if (GraphErrors.tokenRejected(code)) {
            return new ChannelTokenExpiredException();
        }
        if (GraphErrors.appThrottled(code) || GraphErrors.accountThrottled(code)) {
            return new ChannelThrottledException(GraphUsage.regainTime(e.getResponseHeaders()), e);
        }
        return new ChannelSendFailedException("Meta rejected the message", e);
    }

    record SendResponse(@JsonProperty("message_id") String messageId) {
    }

    public record ConnectionToken(UUID id, String encryptedToken, boolean valid) {
    }
}
