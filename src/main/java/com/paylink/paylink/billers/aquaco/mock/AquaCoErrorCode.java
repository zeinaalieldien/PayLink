package com.paylink.paylink.billers.aquaco.mock;

/** All AquaCo error codes in one place. Names and codes are part of the proposed contract. */
public enum AquaCoErrorCode {

    INVALID_XML("AQ-1001", false),
    INVALID_FIELD("AQ-1002", false),
    SUBSCRIBER_NOT_FOUND("AQ-2001", false),
    INVALID_AMOUNT("AQ-3001", false),
    AMOUNT_EXCEEDS_BILL("AQ-3002", false),
    PAYMENT_REFUSED("AQ-3003", false),
    REFERENCE_REUSED("AQ-3004", false),
    INTERNAL_ERROR("AQ-9000", true);

    private final String code;
    private final boolean serverFault;

    AquaCoErrorCode(String code, boolean serverFault) {
        this.code = code;
        this.serverFault = serverFault;
    }

    public String code() {
        return code;
    }

    /** true = soap:Server fault, false = soap:Client fault. */
    public boolean isServerFault() {
        return serverFault;
    }
}
