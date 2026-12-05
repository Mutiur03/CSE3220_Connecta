package com.connecta.backend.realtime.service.session;

public class TooManyTicketsException extends RuntimeException {
    public TooManyTicketsException() {
        super("Too many realtime tickets requested, try again shortly");
    }
}
