package com.connecta.backend.mail.service;

/** What a password reset email says. {@code resetUrl} carries the raw token, so never log this record. */
public record PasswordResetMail(String to, String fullName, String resetUrl) {

    @Override
    public String toString() {
        return "PasswordResetMail[to=" + to + "]";
    }
}
