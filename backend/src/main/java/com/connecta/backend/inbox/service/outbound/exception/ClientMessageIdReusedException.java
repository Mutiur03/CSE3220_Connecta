package com.connecta.backend.inbox.service.outbound.exception;

public class ClientMessageIdReusedException extends RuntimeException {
    public ClientMessageIdReusedException() {
        super("This client message id was already used for another reply");
    }
}
