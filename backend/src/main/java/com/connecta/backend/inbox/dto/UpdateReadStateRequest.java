package com.connecta.backend.inbox.dto;

import jakarta.validation.constraints.NotNull;

public record UpdateReadStateRequest(@NotNull Boolean unread) {
}
