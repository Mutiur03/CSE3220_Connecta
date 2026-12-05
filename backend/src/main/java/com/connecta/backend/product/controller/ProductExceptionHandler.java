package com.connecta.backend.product.controller;

import com.connecta.backend.auth.service.exception.AccountNotAvailableException;
import com.connecta.backend.product.domain.InsufficientStockException;
import com.connecta.backend.product.domain.InvalidStockQuantityException;
import com.connecta.backend.product.service.exception.ProductCategoryNameTakenException;
import com.connecta.backend.product.service.exception.ProductCategoryNotFoundException;
import com.connecta.backend.product.service.image.exception.ProductImageLimitReachedException;
import com.connecta.backend.product.service.image.exception.ProductImageNotFoundException;
import com.connecta.backend.product.service.image.exception.ProductImageTooLargeException;
import com.connecta.backend.product.service.exception.ProductNameTakenException;
import com.connecta.backend.product.service.exception.ProductNotFoundException;
import com.connecta.backend.product.service.exception.ProductSkuTakenException;
import com.connecta.backend.product.service.stock.StockMovementNotFoundException;
import com.connecta.backend.product.service.image.exception.UnsupportedProductImageTypeException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = ProductController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ProductExceptionHandler {
    @ExceptionHandler({ProductNotFoundException.class, ProductCategoryNotFoundException.class,
            StockMovementNotFoundException.class,
            ProductImageNotFoundException.class})
    ProblemDetail notFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidStockQuantityException.class)
    ProblemDetail invalidQuantity(InvalidStockQuantityException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(InsufficientStockException.class)
    ProblemDetail insufficientStock(InsufficientStockException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler({ProductNameTakenException.class, ProductSkuTakenException.class,
            ProductCategoryNameTakenException.class})
    ProblemDetail nameTaken(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(ProductImageTooLargeException.class)
    ProblemDetail imageTooLarge(ProductImageTooLargeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, e.getMessage());
    }

    @ExceptionHandler(UnsupportedProductImageTypeException.class)
    ProblemDetail unsupportedImageType(UnsupportedProductImageTypeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.getMessage());
    }

    @ExceptionHandler(ProductImageLimitReachedException.class)
    ProblemDetail imageLimitReached(ProductImageLimitReachedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler(AccountNotAvailableException.class)
    ProblemDetail accountNotAvailable(AccountNotAvailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }
}
