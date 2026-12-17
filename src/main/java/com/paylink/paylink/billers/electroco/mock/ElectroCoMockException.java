package com.paylink.paylink.billers.electroco.mock;

import org.springframework.http.HttpStatus;

/** An error the ElectroCo mock deliberately reports to its caller. */
public class ElectroCoMockException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    public ElectroCoMockException(HttpStatus status, String errorCode, String message) {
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
