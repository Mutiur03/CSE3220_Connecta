package com.connecta.backend.inbox.service;

public class ClientMessageIdReusedException extends RuntimeException {
    public ClientMessageIdReusedException() {
        super("This client message id was already used for another reply");
    }
}
