package com.connecta.backend.product.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.connecta.backend.product.service.exception.ProductCategoryNameTakenException;
import com.connecta.backend.product.service.exception.ProductCategoryNotFoundException;
import com.connecta.backend.product.service.exception.ProductSkuTakenException;
import com.connecta.backend.product.service.image.exception.ProductImageLimitReachedException;
import com.connecta.backend.product.service.image.exception.ProductImageNotFoundException;
import com.connecta.backend.product.service.image.exception.ProductImageTooLargeException;
import com.connecta.backend.product.service.image.exception.UnsupportedProductImageTypeException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

class ProductExceptionHandlerTests {
    private final ProductExceptionHandler handler = new ProductExceptionHandler();

    private static void assertCleanBody(ProblemDetail problem) {
        String text = problem.getDetail() + " " + problem.getTitle();
        assertFalse(text.contains("Exception"), "class name leaked: " + text);
        assertFalse(text.toLowerCase().contains("select"), "SQL leaked: " + text);
        assertFalse(problem.getProperties() != null && problem.getProperties().containsKey("stackTrace"));
    }

    @Nested
    class CategoryErrors {
        @Test
        void notFoundIsAProblemWithoutInternals() {
            ProblemDetail problem = handler.notFound(new ProductCategoryNotFoundException());

            assertEquals(HttpStatus.NOT_FOUND.value(), problem.getStatus());
            assertEquals("Category not found", problem.getDetail());
            assertCleanBody(problem);
        }

        @Test
        void nameTakenIsAConflictWithoutInternals() {
            ProblemDetail problem = handler.nameTaken(new ProductCategoryNameTakenException());

            assertEquals(HttpStatus.CONFLICT.value(), problem.getStatus());
            assertCleanBody(problem);
        }
    }

    @Nested
    class SkuErrors {
        @Test
        void skuTakenIsAConflictWithoutInternals() {
            ProblemDetail problem = handler.nameTaken(new ProductSkuTakenException());

            assertEquals(HttpStatus.CONFLICT.value(), problem.getStatus());
            assertEquals("A product with this SKU already exists", problem.getDetail());
            assertCleanBody(problem);
        }
    }

    @Nested
    class ImageErrors {
        @Test
        void notFoundIs404() {
            ProblemDetail problem = handler.notFound(new ProductImageNotFoundException());

            assertEquals(HttpStatus.NOT_FOUND.value(), problem.getStatus());
            assertCleanBody(problem);
        }

        @Test
        void tooLargeIs413() {
            ProblemDetail problem = handler.imageTooLarge(new ProductImageTooLargeException());

            assertEquals(413, problem.getStatus());
            assertCleanBody(problem);
        }

        @Test
        void unsupportedTypeIs415() {
            ProblemDetail problem = handler.unsupportedImageType(new UnsupportedProductImageTypeException());

            assertEquals(415, problem.getStatus());
            assertCleanBody(problem);
        }

        @Test
        void limitReachedIs422() {
            ProblemDetail problem = handler.imageLimitReached(new ProductImageLimitReachedException());

            assertEquals(422, problem.getStatus());
            assertCleanBody(problem);
        }
    }
}
