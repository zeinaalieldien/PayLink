package com.paylink.paylink.billers.electroco.mock;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.ErrorResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns errors into ElectroCo-style JSON error bodies.
 * Scoped to the mock controller only, so it never changes error handling of other modules.
 */
@RestControllerAdvice(assignableTypes = ElectroCoMockController.class)
@ConditionalOnProperty(prefix = "paylink.mock.electroco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ElectroCoMockExceptionHandler {

    @ExceptionHandler(ElectroCoMockException.class)
    public ResponseEntity<ErrorResponse> handleMockException(ElectroCoMockException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(new ErrorResponse(ex.getErrorCode(), ex.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_REQUEST_BODY",
                        "Request body is missing or is not valid JSON of the expected shape"));
    }
}
