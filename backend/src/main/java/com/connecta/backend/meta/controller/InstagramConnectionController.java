package com.connecta.backend.meta.controller;

import com.connecta.backend.common.dto.PageResponse;
import com.connecta.backend.meta.dto.MetaAuthorizationStartResponse;
import com.connecta.backend.meta.dto.MetaConnectedAccountResponse;
import com.connecta.backend.meta.service.InstagramConnectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Role rules: starting the Instagram connection, listing and disconnecting its accounts need ADMIN of the organization. The URL
 * rule in SecurityConfig requires ADMIN and the service checks the organization role. A non-member gets 404, an
 * AGENT gets 403.
 */
@RestController
@Tag(name = "Instagram connection", description = "Connects an organization's Instagram professional account")
@RequestMapping("/api/organizations/{organizationId}/meta/instagram")
@RequiredArgsConstructor
class InstagramConnectionController {

    private final InstagramConnectService connections;

    @Operation(summary = "Start connecting an Instagram account: returns the Instagram login URL (ADMIN)",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "The login URL to open in the browser")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "403", description = "The caller is not an ADMIN of this organization")
    @ApiResponse(responseCode = "404", description = "Not found, or the caller is not a member")
    @ApiResponse(responseCode = "503", description = "Instagram is not configured on this server")
    @PostMapping
    MetaAuthorizationStartResponse start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId) {
        return new MetaAuthorizationStartResponse(connections.startConnection(jwt.getSubject(), organizationId));
    }

    @Operation(summary = "List the organization's connected Instagram accounts (ADMIN); no tokens",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "One page of connected accounts")
    @ApiResponse(responseCode = "400", description = "Page or size out of range")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "403", description = "The caller is not an ADMIN of this organization")
    @ApiResponse(responseCode = "404", description = "Not found, or the caller is not a member")
    @GetMapping
    PageResponse<MetaConnectedAccountResponse> list(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID organizationId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE) @Min(1) @Max(PageResponse.MAX_SIZE) int size) {
        var pageable = PageRequest.of(page, size, Sort.by("externalAccountId"));
        return PageResponse.from(connections.connections(jwt.getSubject(), organizationId, pageable),
                MetaConnectedAccountResponse::from);
    }

    @Operation(summary = "Disconnect an Instagram account: unsubscribes its webhooks and deletes its token (ADMIN)",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "204", description = "Disconnected; its conversations stay, unlinked")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "403", description = "The caller is not an ADMIN of this organization")
    @ApiResponse(responseCode = "404", description = "No such account in this organization, or the caller is not a member")
    @DeleteMapping("/{connectionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
            @PathVariable UUID connectionId) {
        connections.disconnect(jwt.getSubject(), organizationId, connectionId);
    }
}
