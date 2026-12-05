package com.connecta.backend.mail.service;

public record PasswordResetMail(String to, String fullName, String resetUrl) {
    @Override
    public String toString() {
        return "PasswordResetMail[to=" + to + "]";
    }
}
