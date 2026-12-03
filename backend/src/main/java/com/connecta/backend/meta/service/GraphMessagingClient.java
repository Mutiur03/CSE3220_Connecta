package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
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

/**
 * Shared send step of the channel adapters (Template Method): builds the text or attachment body, posts it, reads
 * the provider message id and maps Graph errors to domain exceptions. Subclasses supply the connection, the request
 * (URL and auth) and the attachment kinds their channel delivers. When Meta rejects the token (Graph 190 or a
 * revoked permission) the connection is marked invalid in its own short transaction and
 * {@link ChannelTokenExpiredException} is thrown. A rate limit (Graph code 4, 17, 32, 613 or a business use case
 * code) is {@link ChannelThrottledException}; a connection that could not be opened is
 * {@link ChannelUnreachableException}. A send is never retried here, whatever the failure: the outbound queue decides. Every request made
 * to Meta is counted in {@code messaging.send} by channel and outcome (see {@link MessagingMetrics}).
 */
@Slf4j
abstract class GraphMessagingClient implements ChannelClient, AttachmentChannelClient {

    /** Graph error codes for "outside the allowed window" (10) and "person not available" (551). */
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

    /** The connected Page or account that sends for the conversation, with its encrypted token. */
    protected abstract ConnectionToken connectionOf(Conversation conversation);

    /** The Send API request (messages URL and Bearer auth) for the decrypted token. */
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

    /**
     * The Send API body. A reply inside the standard window is a RESPONSE; inside the Human Agent window it carries
     * the HUMAN_AGENT message tag. Any other eligibility is refused before a request is built.
     */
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

    /** The fallback for a conversation without a recorded account: the organization's only account, else a refusal. */
    protected static <T> T onlyAccount(List<T> organizationAccounts) {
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

    /** A failed mark is attached to the rejection; the agent still learns to reconnect. */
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

    /**
     * An I/O failure is a certain failure only when the connection was never opened (refused, connect timeout,
     * unknown host): then the request cannot have reached Meta. Anything later (read timeout, reset, broken
     * response) may follow a request Meta accepted, so the outcome is unknown and a resend could duplicate it.
     */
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

    /** The connection a send uses: its id, its token as stored (encrypted) and whether Meta still accepts it. */
    protected record ConnectionToken(UUID id, String encryptedToken, boolean valid) {
    }
}
