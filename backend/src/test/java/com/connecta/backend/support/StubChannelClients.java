package com.connecta.backend.support;

import com.connecta.backend.inbox.domain.AttachmentKind;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;
import com.connecta.backend.meta.service.channel.AttachmentChannelClient;
import com.connecta.backend.meta.service.channel.AttachmentChannelClientFactory;
import com.connecta.backend.meta.service.channel.ChannelClient;
import com.connecta.backend.meta.service.channel.ChannelClientFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@TestConfiguration(proxyBeanMethods = false)
public class StubChannelClients {
    private final List<Channel> sentOn = new ArrayList<>();
    private final List<Boolean> transactionActive = new ArrayList<>();
    private final List<String> attachmentUrls = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();
    private final AtomicInteger counter = new AtomicInteger();
    private RuntimeException nextFailure;
    private String nextExternalId;
    private final Map<String, RuntimeException> failuresByText = new HashMap<>();
    private final List<RecordingClient> clients = List.of(new RecordingClient(Channel.INSTAGRAM),
            new RecordingClient(Channel.MESSENGER));

    @Bean
    @Primary
    ChannelClientFactory stubChannelClientFactory() {
        return new ChannelClientFactory(List.copyOf(clients));
    }

    @Bean
    @Primary
    AttachmentChannelClientFactory stubAttachmentChannelClientFactory() {
        return new AttachmentChannelClientFactory(List.copyOf(clients));
    }

    public synchronized void reset() {
        sentOn.clear();
        transactionActive.clear();
        attachmentUrls.clear();
        texts.clear();
        failuresByText.clear();
        nextFailure = null;
        nextExternalId = null;
    }

    public synchronized void failNextWith(RuntimeException failure) {
        nextFailure = failure;
    }

    public synchronized void failSendOf(String text, RuntimeException failure) {
        failuresByText.put(text, failure);
    }

    public synchronized void answerNextSendWithId(String externalId) {
        nextExternalId = externalId;
    }

    public synchronized int sends() {
        return sentOn.size();
    }

    public synchronized List<Boolean> transactionDuringSends() {
        return List.copyOf(transactionActive);
    }

    public synchronized List<String> texts() {
        return List.copyOf(texts);
    }

    public synchronized List<String> attachmentUrls() {
        return List.copyOf(attachmentUrls);
    }

    private final class RecordingClient implements ChannelClient, AttachmentChannelClient {
        private final Channel channel;

        RecordingClient(Channel channel) {
            this.channel = channel;
        }

        @Override
        public Channel channel() {
            return channel;
        }

        @Override
        public void requireSendable(Conversation conversation) {
        }

        @Override
        public String send(Conversation conversation, String text, ReplyEligibility eligibility) {
            synchronized (StubChannelClients.this) {
                texts.add(text);
                RuntimeException failure = failuresByText.remove(text);
                if (failure != null) {
                    sentOn.add(channel);
                    transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
                    throw failure;
                }
            }
            return recordSend();
        }

        @Override
        public boolean supports(AttachmentKind kind) {
            return true;
        }

        @Override
        public String sendAttachment(Conversation conversation, AttachmentKind kind, String url,
                ReplyEligibility eligibility) {
            synchronized (StubChannelClients.this) {
                attachmentUrls.add(url);
            }
            return recordSend();
        }

        private String recordSend() {
            synchronized (StubChannelClients.this) {
                sentOn.add(channel);
                transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
                if (nextFailure != null) {
                    RuntimeException failure = nextFailure;
                    nextFailure = null;
                    throw failure;
                }
            }
            synchronized (StubChannelClients.this) {
                if (nextExternalId != null) {
                    String forced = nextExternalId;
                    nextExternalId = null;
                    return forced;
                }
            }
            return "mid.stub." + counter.incrementAndGet();
        }
    }
}
