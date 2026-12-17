package com.paylink.paylink.billers.electrocoV2.v2;

import org.springframework.http.HttpStatus;

/** An error reported by (or detected before calling) ElectroCo API v2. */
public class ElectroCoV2Exception extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    public ElectroCoV2Exception(HttpStatus status, String errorCode, String message) {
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
