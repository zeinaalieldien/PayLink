package com.paylink.paylink.billers.topupnet.callback;

import org.springframework.http.HttpStatus;

/** A callback that PayLink rejects (invalid data, unknown transaction, conflicting result...). */
public class TopUpNetCallbackException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    public TopUpNetCallbackException(HttpStatus status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
