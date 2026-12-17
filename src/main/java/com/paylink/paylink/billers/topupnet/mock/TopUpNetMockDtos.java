package com.paylink.paylink.billers.topupnet.mock;

import java.math.BigDecimal;

/**
 * HTTP request/response shapes of the TopUpNet mock server (API v1).
 * Field names here ARE the JSON field names. Amounts are in EGP (pounds).
 */
public final class TopUpNetMockDtos {

    private TopUpNetMockDtos() {
    }

    /** Body of POST /topups. */
    public record TopUpRequest(
            String phoneNumber,
            BigDecimal amount,
            String reference,
            String callbackUrl) {
    }

    /**
     * Response of POST /topups (status ACCEPTED), GET /topups/{reference} and
     * POST /topups/{reference}/callback (status ACCEPTED, SUCCESS or FAILED).
     * completedAt is null until TopUpNet has decided.
     */
    public record TopUpResponse(
            String status,
            String transactionId,
            String reference,
            String phoneNumber,
            BigDecimal amount,
            String currency,
            String operator,
            String acceptedAt,
            String completedAt) {
    }

    /** Body TopUpNet POSTs to the caller's callbackUrl when the top-up is decided. */
    public record CallbackPayload(
            String transactionId,
            String reference,
            String status,
            String phoneNumber,
            BigDecimal amount,
            String currency,
            String completedAt) {
    }

    /** Body of every error response. */
    public record ErrorResponse(
            String errorCode,
            String message) {
    }
}
