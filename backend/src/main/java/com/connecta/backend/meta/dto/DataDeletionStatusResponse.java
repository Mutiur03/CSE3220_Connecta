package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.service.MetaSignedRequests.ConfirmationCode;
import java.time.Instant;

/** The status of a data-deletion request. Deletion runs when Meta calls, so a known code is always COMPLETED. */
public record DataDeletionStatusResponse(String confirmationCode, String status, Instant requestedAt) {

    static final String COMPLETED = "COMPLETED";

    public static DataDeletionStatusResponse from(ConfirmationCode code) {
        return new DataDeletionStatusResponse(code.code(), COMPLETED, code.issuedAt());
    }
}
