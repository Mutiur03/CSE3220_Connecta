package com.connecta.backend.user.service;

import java.util.UUID;

public record UserEnabledEvent(UUID userId) {
}
