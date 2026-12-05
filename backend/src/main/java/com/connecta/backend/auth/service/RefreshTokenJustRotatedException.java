package com.connecta.backend.auth.service;

public class RefreshTokenJustRotatedException extends InvalidTokenException {
    public RefreshTokenJustRotatedException() {
        super("Refresh token was rotated moments ago");
    }
}
