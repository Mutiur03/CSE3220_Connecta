package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.service.oauth.MetaUserCallbackService.DeletionReceipt;
import com.fasterxml.jackson.annotation.JsonProperty;

public record DataDeletionResponse(String url, @JsonProperty("confirmation_code") String confirmationCode) {
    public static DataDeletionResponse from(DeletionReceipt receipt) {
        return new DataDeletionResponse(receipt.url(), receipt.confirmationCode());
    }
}
