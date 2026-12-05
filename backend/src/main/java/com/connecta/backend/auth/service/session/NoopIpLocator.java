package com.connecta.backend.auth.service.session;

import java.util.Optional;

public class NoopIpLocator implements IpLocator {
    @Override
    public Optional<String> locate(String ip) {
        return Optional.empty();
    }
}
