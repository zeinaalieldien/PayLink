package com.paylink.paylink.billers.aquaco.mock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns every error into an AquaCo SOAP Fault (HTTP 500, text/xml).
 * Scoped to the AquaCo controller only, so other modules' error handling is untouched.
 * Unexpected errors are logged here but never described to the caller.
 */
@RestControllerAdvice(assignableTypes = AquaCoMockController.class)
@ConditionalOnProperty(prefix = "paylink.mock.aquaco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AquaCoMockExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(AquaCoMockExceptionHandler.class);

    @ExceptionHandler(AquaCoMockException.class)
    public ResponseEntity<String> handleAquaCoError(AquaCoMockException ex) {
        return fault(ex.getErrorCode(), ex.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<String> handleMissingBody(HttpMessageNotReadableException ex) {
        return fault(AquaCoErrorCode.INVALID_XML, "Request body is missing");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<String> handleUnexpected(Exception ex) {
        log.error("Unexpected error in AquaCo mock", ex);
        return fault(AquaCoErrorCode.INTERNAL_ERROR, "AquaCo internal error");
    }

    private ResponseEntity<String> fault(AquaCoErrorCode code, String message) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(AquaCoMockController.XML_UTF8)
                .body(AquaCoXmlWriter.fault(code, message));
    }
}
