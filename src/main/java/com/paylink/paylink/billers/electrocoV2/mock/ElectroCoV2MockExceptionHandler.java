package com.paylink.paylink.billers.electrocoV2.mock;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2ErrorResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Exception;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns errors into ElectroCo v2-style JSON error bodies. Scoped to the v2 mock controller only. */
@RestControllerAdvice(assignableTypes = ElectroCoV2MockController.class)
@ConditionalOnProperty(prefix = "paylink.mock.electroco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ElectroCoV2MockExceptionHandler {

    @ExceptionHandler(ElectroCoV2Exception.class)
    public ResponseEntity<V2ErrorResponse> handleV2Exception(ElectroCoV2Exception ex) {
        return ResponseEntity.status(ex.getStatus()).body(new V2ErrorResponse(ex.getErrorCode(), ex.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<V2ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest().body(new V2ErrorResponse("INVALID_REQUEST_BODY",
                "Request body is missing or is not valid JSON of the expected shape"));
    }
}
