package com.connecta.backend.mail.service;

public record InvitationMail(String to, String organizationName, String inviterName, String role, String acceptUrl) {
    @Override
    public String toString() {
        return "InvitationMail[to=" + to + ", organization=" + organizationName + "]";
    }
}
