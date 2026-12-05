package com.connecta.backend.meta.service.history;

import com.connecta.backend.config.HistoryImportProperties;
import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.meta.domain.WebhookObject;
import com.connecta.backend.meta.service.graph.GraphAuth;
import com.connecta.backend.meta.service.graph.GraphErrors;
import com.connecta.backend.meta.service.graph.GraphRateLimiter;
import com.connecta.backend.meta.service.graph.exception.GraphThrottledException;
import com.connecta.backend.meta.service.history.exception.HistoryFetchException;
import com.connecta.backend.meta.service.history.exception.HistoryPermissionException;
import com.connecta.backend.meta.service.webhook.NormalizedAttachment;
import com.connecta.backend.meta.service.webhook.NormalizedMessage.Direction;
import com.connecta.backend.meta.service.webhook.NormalizedMessage;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

@Slf4j
abstract class GraphHistoryClient implements ConversationHistoryClient {
    private static final String FIELDS_WITH_ATTACHMENTS = "participants,messages.limit(%d){id,message,from,"
            + "created_time,attachments{mime_type,name,file_url,image_data{url},video_data{url}}}";
    private static final String FIELDS_WITHOUT_ATTACHMENTS =
            "participants,messages.limit(%d){id,message,from,created_time}";

    private static final int EMBEDDED_MESSAGES = 50;
    private static final int INVALID_FIELD_CODE = 100;
    private static final String URL = "url";
    private static final DateTimeFormatter GRAPH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ");
    private static final int HTTPS_PORT = 443;
    private static final int PERMISSION_CODE_DENIED = 10;

    private final HistoryImportProperties limits;
    private final GraphRateLimiter rateLimiter;
    private final RestClient graph;
    private final String hostName;

    protected GraphHistoryClient(RestClient.Builder restClients, String host, String graphVersion,
            HistoryImportProperties limits, GraphRateLimiter rateLimiter) {
        this.limits = limits;
        this.rateLimiter = rateLimiter;
        this.hostName = URI.create(host).getHost();
        this.graph = restClients.baseUrl(host + graphVersion).build();
    }

    protected static RestClient.Builder timedBuilder(HistoryImportProperties limits) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(limits.requestTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(limits.requestTimeout());
        return RestClient.builder().requestFactory(factory);
    }

    protected abstract WebhookObject object();

    protected abstract String platform();

    protected List<NormalizedAttachment> linksOf(String messageId, GraphReader graph) {
        return List.of();
    }

    @FunctionalInterface
    protected interface GraphReader {
        JsonNode get(String uriTemplate, Object... variables);
    }

    @Override
    public Iterator<HistoryConversation> conversations(String accountExternalId, String accessToken) {
        return conversations(accountExternalId, accessToken, HistoryBounds.of(limits));
    }

    @Override
    public Iterator<HistoryConversation> conversations(String accountExternalId, String accessToken,
            HistoryBounds bounds) {
        return new Pages(accountExternalId, accessToken, bounds);
    }

    private final class Pages implements Iterator<HistoryConversation> {
        private final String accountId;
        private final String token;
        private final Deque<HistoryConversation> buffer = new ArrayDeque<>();
        private boolean started;

        private boolean caughtUp;
        private URI nextUrl;
        private int conversationPages;
        private int conversationsSeen;
        private int fetchedMessages;

        private int graphRequests;

        private int lookupRequests;
        private final Set<URI> followed = new HashSet<>();
        private final HistoryBounds bounds;

        Pages(String accountId, String token, HistoryBounds bounds) {
            this.accountId = accountId;
            this.token = token;
            this.bounds = bounds;
        }

        @Override
        public boolean hasNext() {
            while (buffer.isEmpty() && (!started || nextUrl != null)) {
                loadPage();
            }
            return !buffer.isEmpty();
        }

        @Override
        public HistoryConversation next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return buffer.poll();
        }

        private void loadPage() {
            JsonNode page = started ? fetch(nextRequest()) : fetchFirstPage();
            started = true;
            conversationPages++;
            conversationsSeen += page.path("data").size();
            log.info("Meta history ({}): conversation page {}: {} conversations, {} so far", platform(),
                    conversationPages, page.path("data").size(), conversationsSeen);
            for (JsonNode conversation : page.path("data")) {
                if (olderThanSince(conversation)) {
                    caughtUp = true;
                    break;
                }
                parse(conversation, accountId, this).ifPresent(buffer::add);
            }
            URI next = caughtUp ? null : nextLink(page);
            if (next == null) {
                log.info("Meta history ({}): end of the conversation list after {} pages, {} conversations",
                        platform(), conversationPages, conversationsSeen);
            }
            if (next != null && !mayFollow(next, "the conversation list")) {
                markLastTruncated();
                next = null;
            }
            nextUrl = next;
        }

        private boolean mayFollow(URI next, String list) {
            if (graphRequests >= limits.maxGraphPages()) {
                log.warn("Meta history paging stopped in {}: page cap of {} reached", list, limits.maxGraphPages());
                return false;
            }
            if (!followed.add(next)) {
                log.warn("Meta history paging stopped in {}: Meta repeated a paging link", list);
                return false;
            }
            return true;
        }

        private void markLastTruncated() {
            HistoryConversation last = buffer.pollLast();
            if (last != null) {
                buffer.addLast(new HistoryConversation(last.peerId(), last.peerName(), last.messages(), true));
            }
        }

        private JsonNode fetchFirstPage() {
            try {
                return send(firstRequest(FIELDS_WITH_ATTACHMENTS));
            } catch (RestClientResponseException e) {
                if (!rejectsFields(e)) {
                    throw mapError(e);
                }
            }
            log.warn("Meta history rejected the attachment fields; importing without attachments");
            return fetch(firstRequest(FIELDS_WITHOUT_ATTACHMENTS));
        }

        private RestClient.RequestHeadersSpec<?> firstRequest(String fieldList) {
            String fields = fieldList.formatted(Math.min(bounds.messagesPerConversation(), EMBEDDED_MESSAGES));
            return graph.get().uri("/{id}/conversations?platform={platform}&fields={fields}&limit={limit}",
                    accountId, platform(), fields, limits.pageSize());
        }

        private JsonNode read(String uriTemplate, Object... variables) {
            return fetch(graph.get().uri(uriTemplate, variables), true);
        }

        private List<NormalizedAttachment> lookUpLinks(String messageId) {
            if (lookupRequests >= limits.maxGraphPages()) {
                return List.of();
            }
            try {
                return linksOf(messageId, this::read);
            } catch (GraphThrottledException e) {
                throw e;
            } catch (HistoryFetchException | HistoryPermissionException e) {
                log.info("Meta message lookup skipped: {}", e.getClass().getSimpleName());
                return List.of();
            }
        }

        private RestClient.RequestHeadersSpec<?> nextRequest() {
            return graph.get().uri(nextUrl);
        }

        private JsonNode fetch(RestClient.RequestHeadersSpec<?> request) {
            return fetch(request, false);
        }

        private JsonNode fetch(RestClient.RequestHeadersSpec<?> request, boolean lookup) {
            try {
                return send(request, lookup);
            } catch (RestClientResponseException e) {
                throw mapError(e);
            }
        }

        private JsonNode send(RestClient.RequestHeadersSpec<?> request) {
            return send(request, false);
        }

        private JsonNode send(RestClient.RequestHeadersSpec<?> request, boolean lookup) {
            if (lookup) {
                lookupRequests++;
            } else {
                graphRequests++;
            }
            try {
                ResponseEntity<JsonNode> response = request.headers(GraphAuth.bearer(token))
                        .accept(MediaType.APPLICATION_JSON).retrieve().toEntity(JsonNode.class);
                Optional<GraphThrottledException> throttle = rateLimiter.throttleOf(response.getHeaders(), null);
                if (throttle.isPresent()) {
                    throw throttle.get();
                }
                JsonNode body = response.getBody();
                if (body == null) {
                    throw new HistoryFetchException("Meta returned an empty history response");
                }
                return body;
            } catch (RestClientResponseException e) {
                throw e;
            } catch (RestClientException e) {
                log.warn("Meta history request failed: {}", e.getClass().getSimpleName());
                throw new HistoryFetchException("Meta history request failed", GraphAuth.scrubbed(e));
            }
        }

        private List<JsonNode> messagesOf(JsonNode edge, Truncation truncation) {
            List<JsonNode> messages = new ArrayList<>();
            JsonNode page = edge;
            URI next;
            do {
                page.path("data").forEach(messages::add);
                fetchedMessages += page.path("data").size();
                next = nextLink(page);
                if (next != null && olderThanSince(lastOf(page))) {
                    next = null;
                    break;
                }
                if (next != null && (!withinLimits(messages.size()) || !mayFollow(next, "the messages of a conversation"))) {
                    break;
                }
                page = next == null ? page : fetch(graph.get().uri(next));
            } while (next != null);
            int keep = bounds.messagesPerConversation();
            truncation.more = next != null || messages.size() > keep;
            List<JsonNode> kept = messages.size() > keep ? messages.subList(0, keep) : messages;
            return bounds.since() == null ? kept : kept.stream().filter(m -> !olderThanSince(m)).toList();
        }

        private JsonNode lastOf(JsonNode page) {
            JsonNode data = page.path("data");
            return data.isEmpty() ? data : data.get(data.size() - 1);
        }

        private boolean olderThanSince(JsonNode node) {
            Instant since = bounds.since();
            if (since == null) {
                return false;
            }
            JsonNode message = node.has("messages") ? node.path("messages").path("data").path(0) : node;
            Instant at = parseTime(message.path("created_time").asText(""));
            return at != null && at.isBefore(since);
        }

        private boolean withinLimits(int conversationMessages) {
            return conversationMessages < bounds.messagesPerConversation() && fetchedMessages < bounds.maxMessages();
        }
    }

    private static final class Truncation {
        boolean more;
    }

    private URI nextLink(JsonNode page) {
        String next = page.path("paging").path("next").asText("");
        return next.isBlank() ? null : requireSameHost(next);
    }

    private URI requireSameHost(String next) {
        URI link;
        try {
            link = URI.create(next);
        } catch (IllegalArgumentException e) {
            throw new HistoryFetchException("Meta returned an unreadable paging link");
        }
        boolean sameHost = "https".equalsIgnoreCase(link.getScheme()) && hostName.equalsIgnoreCase(link.getHost())
                && link.getUserInfo() == null && (link.getPort() == -1 || link.getPort() == HTTPS_PORT);
        if (!sameHost) {
            throw new HistoryFetchException("Meta returned a paging link to an unexpected host");
        }
        return GraphAuth.withoutToken(link);
    }

    private RuntimeException mapError(RestClientResponseException e) {
        Integer code = GraphErrors.code(e);
        log.warn("Meta history rejected: status {}, graph code {}", e.getStatusCode().value(), code);
        Optional<GraphThrottledException> throttle = rateLimiter.throttleOf(e.getResponseHeaders(), code);
        if (throttle.isPresent()) {
            return throttle.get();
        }
        if (code != null && isPermissionCode(code)) {
            return new HistoryPermissionException();
        }
        return new HistoryFetchException("Meta rejected the history request", e);
    }

    private static boolean rejectsFields(RestClientResponseException e) {
        Integer code = GraphErrors.code(e);
        return e.getStatusCode().value() == HttpStatus.BAD_REQUEST.value() && code != null
                && code == INVALID_FIELD_CODE;
    }

    private static boolean isPermissionCode(int code) {
        return code == PERMISSION_CODE_DENIED || GraphErrors.tokenRejected(code);
    }

    private Optional<HistoryConversation> parse(JsonNode conversation, String accountId, Pages pages) {
        JsonNode peer = peerOf(conversation.path("participants").path("data"), accountId);
        if (peer == null) {
            return Optional.empty();
        }
        String peerId = peer.path("id").asText("");
        Truncation truncation = new Truncation();
        List<JsonNode> rawMessages = pages.messagesOf(conversation.path("messages"), truncation);
        List<NormalizedMessage> messages = new ArrayList<>();
        String name = nameOf(peer);
        for (JsonNode message : rawMessages) {
            JsonNode from = message.path("from");
            boolean outbound = accountId.equals(from.path("id").asText(""));
            if (name == null && !outbound) {
                name = nameOf(from);
            }
            toMessage(message, peerId, outbound, pages).ifPresent(messages::add);
        }
        Collections.reverse(messages);
        return Optional.of(new HistoryConversation(peerId, name, List.copyOf(messages), truncation.more));
    }

    private static JsonNode peerOf(JsonNode participants, String accountId) {
        for (JsonNode participant : participants) {
            String id = participant.path("id").asText("");
            if (!id.isBlank() && !id.equals(accountId)) {
                return participant;
            }
        }
        return null;
    }

    private static String nameOf(JsonNode person) {
        String name = person.path("name").asText("");
        if (!name.isBlank()) {
            return name;
        }
        String username = person.path("username").asText("");
        return username.isBlank() ? null : username;
    }

    private Optional<NormalizedMessage> toMessage(JsonNode message, String peerId, boolean outbound, Pages pages) {
        String id = message.path("id").asText("");
        Instant sentAt = parseTime(message.path("created_time").asText(""));
        if (id.isBlank() || sentAt == null) {
            return Optional.empty();
        }
        List<NormalizedAttachment> attachments = attachmentsOf(message);
        String text = message.path("message").asText("");
        if (text.isBlank() && attachments.isEmpty()) {
            attachments = pages.lookUpLinks(id);
        }
        if (text.isBlank()) {
            text = attachments.isEmpty() ? AttachmentKind.FILE.label() : attachments.get(0).label();
        }
        return Optional.of(new NormalizedMessage(object(), id, peerId,
                outbound ? Direction.OUTBOUND : Direction.INBOUND, text, sentAt, attachments));
    }

    private static List<NormalizedAttachment> attachmentsOf(JsonNode message) {
        List<NormalizedAttachment> found = new ArrayList<>();
        for (JsonNode attachment : message.path("attachments").path("data")) {
            toAttachment(attachment).ifPresent(found::add);
        }
        return found;
    }

    private static Optional<NormalizedAttachment> toAttachment(JsonNode attachment) {
        String name = attachment.path("name").asText("");
        String mimeType = attachment.path("mime_type").asText("");
        String image = attachment.path("image_data").path(URL).asText("");
        if (!image.isBlank()) {
            return NormalizedAttachment.of(AttachmentKind.IMAGE, image, name, mimeType);
        }
        String video = attachment.path("video_data").path(URL).asText("");
        if (!video.isBlank()) {
            return NormalizedAttachment.of(AttachmentKind.VIDEO, video, name, mimeType);
        }
        return NormalizedAttachment.of(kindOfMimeType(mimeType), attachment.path("file_url").asText(""), name,
                mimeType);
    }

    private static AttachmentKind kindOfMimeType(String mimeType) {
        String type = mimeType.toLowerCase(Locale.ROOT);
        if (type.startsWith("image/")) {
            return AttachmentKind.IMAGE;
        }
        if (type.startsWith("video/")) {
            return AttachmentKind.VIDEO;
        }
        return type.startsWith("audio/") ? AttachmentKind.AUDIO : AttachmentKind.FILE;
    }

    private static Instant parseTime(String value) {
        try {
            return OffsetDateTime.parse(value, GRAPH_TIME).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
