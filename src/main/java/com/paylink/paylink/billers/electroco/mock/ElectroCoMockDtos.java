package com.paylink.paylink.billers.electroco.mock;

import java.math.BigDecimal;

/**
 * HTTP request/response shapes of the ElectroCo mock server (API v1).
 * Field names here ARE the JSON field names. Amounts are in EGP (pounds).
 */
public final class ElectroCoMockDtos {

    private ElectroCoMockDtos() {
    }

    /** Response of GET /bills/{meterNumber}. */
    public record BillInquiryResponse(
            String meterNumber,
            String customerName,
            BigDecimal amountDue,
            String currency,
            String billingPeriod,
            String dueDate) {
    }

    /** Body of POST /payments. */
    public record PaymentRequest(
            String meterNumber,
            BigDecimal amount,
            String reference) {
    }

    /** Response of POST /payments and GET /payments/{reference}. */
    public record PaymentResponse(
            String status,
            String transactionId,
            String reference,
            String meterNumber,
            BigDecimal amount,
            String currency,
            String paidAt) {
    }

    /** Body of every error response. */
    public record ErrorResponse(
            String errorCode,
            String message) {
    }
}
