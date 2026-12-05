package com.connecta.backend.auth.service.session;

import java.util.Optional;

public interface IpLocator {
    Optional<String> locate(String ip);
}
