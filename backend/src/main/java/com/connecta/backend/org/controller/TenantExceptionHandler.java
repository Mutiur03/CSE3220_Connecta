package com.connecta.backend.org.controller;

import com.connecta.backend.org.service.exception.InsufficientOrganizationRoleException;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class TenantExceptionHandler {
    @ExceptionHandler(NotAMemberException.class)
    ProblemDetail notAMember(NotAMemberException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InsufficientOrganizationRoleException.class)
    ProblemDetail insufficientRole(InsufficientOrganizationRoleException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
    }
}
