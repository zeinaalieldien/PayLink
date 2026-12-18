package com.paylink.paylink.billers.topupnet.callback;

import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.ErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * JSON error bodies for the callback endpoint. Scoped to the callback controller only,
 * so it never changes error handling of other modules.
 */
@RestControllerAdvice(assignableTypes = TopUpNetCallbackController.class)
public class TopUpNetCallbackExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(TopUpNetCallbackExceptionHandler.class);

    @ExceptionHandler(TopUpNetCallbackException.class)
    public ResponseEntity<ErrorResponse> handleCallbackException(TopUpNetCallbackException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(new ErrorResponse(ex.getErrorCode(), ex.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_REQUEST_BODY",
                        "Request body is missing or is not valid JSON of the expected shape"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unexpected error while handling a TopUpNet callback", ex);
        return ResponseEntity.internalServerError()
                .body(new ErrorResponse("UNEXPECTED_ERROR", "Unexpected error while processing the callback"));
    }
}
