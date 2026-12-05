package com.connecta.backend.org.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptNewInvitationRequest(
        @NotBlank @Size(max = AcceptInvitationRequest.TOKEN_MAX_LENGTH) String token,
        @NotBlank @Size(max = 150) String fullName,

        @NotBlank @Size(min = 8, max = 72) String password) {
}
