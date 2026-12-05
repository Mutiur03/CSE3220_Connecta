package com.connecta.backend.meta.service;

public class MetaNotConfiguredException extends RuntimeException {
    public MetaNotConfiguredException() {
        super("Meta is not configured on this server");
    }
}
