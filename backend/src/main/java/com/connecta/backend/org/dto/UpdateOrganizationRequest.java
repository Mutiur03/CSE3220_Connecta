package com.connecta.backend.org.dto;

import com.connecta.backend.org.domain.Organization;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateOrganizationRequest(
        @NotBlank @Size(max = Organization.NAME_MAX_LENGTH) String name) {
}
