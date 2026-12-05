package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.service.oauth.MetaSignedRequests.ConfirmationCode;
import java.time.Instant;

public record DataDeletionStatusResponse(String confirmationCode, String status, Instant requestedAt) {
    static final String COMPLETED = "COMPLETED";

    public static DataDeletionStatusResponse from(ConfirmationCode code) {
        return new DataDeletionStatusResponse(code.code(), COMPLETED, code.issuedAt());
    }
}
