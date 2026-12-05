package com.connecta.backend.realtime.service;

/** A socket command is unknown, or an argument is missing or malformed. Answered with INVALID. */
public class InvalidCommandException extends RuntimeException {

    public InvalidCommandException(String message) {
        super(message);
    }
}
