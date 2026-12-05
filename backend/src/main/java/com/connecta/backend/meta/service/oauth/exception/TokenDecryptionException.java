package com.connecta.backend.meta.service.oauth.exception;

public class TokenDecryptionException extends RuntimeException {
    public TokenDecryptionException(Throwable cause) {
        super("Stored Meta token could not be decrypted", cause);
    }
}
