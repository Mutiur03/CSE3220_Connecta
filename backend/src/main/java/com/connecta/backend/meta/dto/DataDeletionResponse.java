package com.connecta.backend.meta.dto;

import com.connecta.backend.meta.service.MetaUserCallbackService.DeletionReceipt;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Meta's required answer to a data-deletion callback; Meta fixes the snake_case field name. */
public record DataDeletionResponse(String url, @JsonProperty("confirmation_code") String confirmationCode) {

    public static DataDeletionResponse from(DeletionReceipt receipt) {
        return new DataDeletionResponse(receipt.url(), receipt.confirmationCode());
    }
}
