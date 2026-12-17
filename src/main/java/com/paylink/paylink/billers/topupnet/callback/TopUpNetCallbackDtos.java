package com.paylink.paylink.billers.topupnet.callback;

import java.math.BigDecimal;

/**
 * HTTP shapes of PayLink's TopUpNet callback receiver.
 * The request has the same JSON fields that TopUpNet (and the TopUpNet mock) POSTs.
 */
public final class TopUpNetCallbackDtos {

    private TopUpNetCallbackDtos() {
    }

    /** Body of POST /api/billers/topupnet/callback. status is SUCCESS or FAILED. */
    public record CallbackRequest(
            String transactionId,
            String reference,
            String status,
            String phoneNumber,
            BigDecimal amount,
            String currency,
            String completedAt) {
    }

    /** result is PROCESSED (first callback) or DUPLICATE_IGNORED (same final status seen before). */
    public record CallbackResponse(
            String result,
            String reference,
            String status) {
    }

    /** Body of every error response. */
    public record ErrorResponse(
            String errorCode,
            String message) {
    }
}
