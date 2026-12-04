package com.connecta.backend.auth.controller;

import com.connecta.backend.auth.dto.ForgotPasswordRequest;
import com.connecta.backend.auth.dto.ResetPasswordRequest;
import com.connecta.backend.auth.service.PasswordResetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Forgot-password flow for a signed-out visitor. Public: the emailed single-use token is the check. */
@RestController
@Tag(name = "Password reset", description = "Choose a new password through an emailed link")
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class PasswordResetController {

    private final PasswordResetService resets;

    @Operation(summary = "Email a password reset link. Always 202, so accounts cannot be probed")
    @ApiResponse(responseCode = "202", description = "Accepted; a link is sent when the account exists")
    @ApiResponse(responseCode = "400", description = "Invalid input")
    @PostMapping("/password-reset-requests")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void request(@Valid @RequestBody ForgotPasswordRequest request) {
        resets.request(request.email());
    }

    @Operation(summary = "Set a new password with a reset token and sign out every device")
    @ApiResponse(responseCode = "204", description = "Password changed")
    @ApiResponse(responseCode = "400", description = "Invalid input")
    @ApiResponse(responseCode = "422", description = "The link is invalid, expired or already used")
    @PostMapping("/password-resets")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody ResetPasswordRequest request) {
        resets.reset(request.token(), request.newPassword());
    }
}
