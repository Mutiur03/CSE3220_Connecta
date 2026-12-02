package com.connecta.backend.inbox.domain;

/** Whether the connection behind a conversation can send and receive. OK also covers "no connection known". */
public enum ChannelHealth {
    OK,
    RECONNECT_NEEDED,
    SUBSCRIPTION_FAILED
}
