package com.connecta.backend.meta.service;

import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.inbox.domain.Conversation;
import com.connecta.backend.inbox.domain.ReplyEligibility;

/**
 * Sends one text message to a customer on one Meta channel (Adapter): the inbox never sees Meta's API.
 * Receiving is not part of this contract; webhook parsing lives in the intake classes.
 */
public interface ChannelClient {

    Channel channel();

    /**
     * Checks, without calling Meta, that a send for this conversation can start: the connected account exists, its
     * stored token is readable and Meta did not reject it. The reply endpoints ask this before queuing a reply, so
     * the agent hears about a broken connection at once.
     *
     * @throws ChannelNotConnectedException the conversation's account is gone or the organization has none
     * @throws ConversationNotLinkedException no recorded account and the organization has several
     * @throws TokenDecryptionException the stored token cannot be read
     * @throws ChannelTokenExpiredException Meta rejected the token earlier; reconnect the channel
     */
    void requireSendable(Conversation conversation);

    /**
     * Sends the text to the conversation's customer from the connected account the conversation belongs to and
     * returns the provider message id, which the later webhook echo carries. A conversation without a recorded
     * account (older rows, or its account was disconnected) falls back to the organization's account only when
     * it has exactly one. {@code eligibility} is the caller's reply decision: STANDARD sends a plain response,
     * HUMAN_AGENT sends with Meta's HUMAN_AGENT tag; any other value is refused without a call.
     *
     * @throws ChannelNotConnectedException the conversation's account is gone or the organization has none
     * @throws ConversationNotLinkedException no recorded account and the organization has several
     * @throws MessagingWindowClosedException the eligibility allows no reply, or Meta refused for the window or
     *     policy
     * @throws ChannelSendFailedException any other failure to deliver
     */
    String send(Conversation conversation, String text, ReplyEligibility eligibility);
}
