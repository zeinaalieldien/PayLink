package com.paylink.paylink.billers.adapter;

/** A biller communication or protocol failure, kept separate from payment orchestration. */
public class BillerIntegrationException extends RuntimeException {
    private final String billerCode;
    private final String errorCode;
    private final boolean timeout;

    public BillerIntegrationException(String billerCode, String errorCode, String message, boolean timeout, Throwable cause) {
        super(message, cause);
        this.billerCode = billerCode;
        this.errorCode = errorCode;
        this.timeout = timeout;
    }
    public String getBillerCode() { return billerCode; }
    public String getErrorCode() { return errorCode; }
    public boolean isTimeout() { return timeout; }
}
