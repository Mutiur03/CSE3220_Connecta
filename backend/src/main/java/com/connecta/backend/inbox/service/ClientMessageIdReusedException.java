package com.connecta.backend.inbox.service;

/** A client message id already names a reply of another sender or another conversation. */
public class ClientMessageIdReusedException extends RuntimeException {

    public ClientMessageIdReusedException() {
        super("This client message id was already used for another reply");
    }
}
