package com.connecta.backend.mail.service;

public interface PasswordResetMailer {
    void send(PasswordResetMail mail);
}
