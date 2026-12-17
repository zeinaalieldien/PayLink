package com.paylink.paylink.billers.topupnet.mock;

import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.ErrorResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns errors into TopUpNet-style JSON error bodies.
 * Scoped to the mock controller only, so it never changes error handling of other modules.
 */
@RestControllerAdvice(assignableTypes = TopUpNetMockController.class)
@ConditionalOnProperty(prefix = "paylink.mock.topupnet", name = "enabled", havingValue = "true", matchIfMissing = true)
public class TopUpNetMockExceptionHandler {

    @ExceptionHandler(TopUpNetMockException.class)
    public ResponseEntity<ErrorResponse> handleMockException(TopUpNetMockException ex) {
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
