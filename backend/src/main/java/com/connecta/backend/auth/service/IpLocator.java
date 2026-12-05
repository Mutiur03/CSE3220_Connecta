package com.connecta.backend.auth.service;

import java.util.Optional;

public interface IpLocator {
    Optional<String> locate(String ip);
}
