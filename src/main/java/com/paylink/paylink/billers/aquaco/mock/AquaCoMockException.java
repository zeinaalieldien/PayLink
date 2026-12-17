package com.paylink.paylink.billers.aquaco.mock;

/** An error the AquaCo mock deliberately reports to its caller as a SOAP fault. */
public class AquaCoMockException extends RuntimeException {

    private final AquaCoErrorCode errorCode;

    public AquaCoMockException(AquaCoErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public AquaCoErrorCode getErrorCode() {
        return errorCode;
    }
}
