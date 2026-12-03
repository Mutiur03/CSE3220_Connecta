package com.connecta.backend.meta.controller;

import com.connecta.backend.meta.dto.DataDeletionResponse;
import com.connecta.backend.meta.dto.DataDeletionStatusResponse;
import com.connecta.backend.meta.service.MetaUserCallbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Meta's deauthorize and data-deletion callbacks, set in both the Facebook and the Instagram app dashboards. Meta
 * calls them without a token, so they are public in SecurityConfig: the signed_request, verified with the app
 * secret, is the check. The status route is public too: it shows only whether a code this server issued is done.
 */
@RestController
@Tag(name = "Meta user callbacks", description = "Meta's deauthorize and data-deletion callbacks")
@RequestMapping("/api/meta")
@RequiredArgsConstructor
class MetaUserCallbackController {

    private static final String SIGNED_REQUEST = "signed_request";

    private final MetaUserCallbackService callbacks;

    @Operation(summary = "Meta's deauthorize callback: marks the user's connections invalid")
    @ApiResponse(responseCode = "200", description = "Handled (also when no connection belongs to the user)")
    @ApiResponse(responseCode = "400", description = "signed_request is missing")
    @ApiResponse(responseCode = "401", description = "signed_request is malformed or its signature does not match")
    @ApiResponse(responseCode = "503", description = "No Meta app secret is configured")
    @PostMapping(path = "/deauthorize", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    void deauthorize(@RequestParam(SIGNED_REQUEST) String signedRequest) {
        callbacks.deauthorize(signedRequest);
    }

    @Operation(summary = "Meta's data-deletion callback: deletes the user's connections and tokens")
    @ApiResponse(responseCode = "200", description = "Deleted: {url, confirmation_code}, as Meta requires")
    @ApiResponse(responseCode = "400", description = "signed_request is missing")
    @ApiResponse(responseCode = "401", description = "signed_request is malformed or its signature does not match")
    @ApiResponse(responseCode = "503", description = "No Meta app secret or base URL is configured")
    @PostMapping(path = "/data-deletion", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    DataDeletionResponse deleteData(@RequestParam(SIGNED_REQUEST) String signedRequest) {
        return DataDeletionResponse.from(callbacks.deleteUserData(signedRequest));
    }

    @Operation(summary = "The status of a data-deletion request, by its confirmation code")
    @ApiResponse(responseCode = "200", description = "{confirmationCode, status COMPLETED, requestedAt}")
    @ApiResponse(responseCode = "404", description = "The code was not issued by this server")
    @GetMapping("/data-deletion/{code}")
    DataDeletionStatusResponse deletionStatus(@PathVariable String code) {
        return DataDeletionStatusResponse.from(callbacks.deletionStatus(code));
    }
}
