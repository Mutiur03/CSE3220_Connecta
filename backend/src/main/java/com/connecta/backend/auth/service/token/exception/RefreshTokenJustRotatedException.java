package com.connecta.backend.auth.service.token.exception;

public class RefreshTokenJustRotatedException extends InvalidTokenException {
    public RefreshTokenJustRotatedException() {
        super("Refresh token was rotated moments ago");
    }
}
