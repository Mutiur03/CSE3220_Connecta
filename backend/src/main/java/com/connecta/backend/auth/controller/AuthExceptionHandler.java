package com.connecta.backend.auth.controller;

import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.auth.service.exception.EmailAlreadyUsedException;
import com.connecta.backend.auth.service.exception.InvalidCredentialsException;
import com.connecta.backend.auth.service.password.exception.InvalidPasswordResetTokenException;
import com.connecta.backend.auth.service.token.exception.InvalidTokenException;
import com.connecta.backend.auth.service.password.exception.PasswordUnchangedException;
import com.connecta.backend.auth.service.token.exception.RefreshTokenJustRotatedException;
import com.connecta.backend.auth.service.session.SessionNotFoundException;
import com.connecta.backend.auth.service.exception.SetupRequiredException;
import com.connecta.backend.auth.service.password.exception.WrongPasswordException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = AuthController.class)
class AuthExceptionHandler {
    @ExceptionHandler({EmailAlreadyUsedException.class, SetupRequiredException.class})
    ProblemDetail conflict(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(RefreshTokenJustRotatedException.class)
    ProblemDetail justRotated(RefreshTokenJustRotatedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(InvalidTokenException.class)
    ProblemDetail invalidToken(InvalidTokenException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(AccountNotAvailableException.class)
    ProblemDetail accountNotAvailable(AccountNotAvailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail invalidCredentials(InvalidCredentialsException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler({WrongPasswordException.class, PasswordUnchangedException.class,
            InvalidPasswordResetTokenException.class})
    ProblemDetail passwordRule(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }

    @ExceptionHandler(SessionNotFoundException.class)
    ProblemDetail sessionNotFound(SessionNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }
}
