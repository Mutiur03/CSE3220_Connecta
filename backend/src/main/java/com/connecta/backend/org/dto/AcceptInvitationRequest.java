package com.connecta.backend.org.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptInvitationRequest(@NotBlank @Size(max = AcceptInvitationRequest.TOKEN_MAX_LENGTH) String token) {
    public static final int TOKEN_MAX_LENGTH = 128;
}
