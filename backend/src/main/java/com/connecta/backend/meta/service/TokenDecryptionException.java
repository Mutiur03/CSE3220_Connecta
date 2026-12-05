package com.connecta.backend.meta.service;

public class TokenDecryptionException extends RuntimeException {
    public TokenDecryptionException(Throwable cause) {
        super("Stored Meta token could not be decrypted", cause);
    }
}
