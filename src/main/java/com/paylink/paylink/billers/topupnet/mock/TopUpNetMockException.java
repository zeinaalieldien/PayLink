package com.paylink.paylink.billers.topupnet.mock;

import org.springframework.http.HttpStatus;

/** An error the TopUpNet mock deliberately reports to its caller. */
public class TopUpNetMockException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    public TopUpNetMockException(HttpStatus status, String errorCode, String message) {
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
