package com.connecta.backend.org.dto;

import java.util.UUID;

public record AssignableResponse(UUID membershipId, boolean assignable) {
}
