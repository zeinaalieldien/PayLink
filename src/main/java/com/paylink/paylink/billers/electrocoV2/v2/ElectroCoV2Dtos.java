package com.paylink.paylink.billers.electrocoV2.v2;

import java.math.BigDecimal;

/**
 * ElectroCo API v2 shapes.
 *
 * The V2* records are the WIRE format: their field names ARE the JSON field names and amounts are in
 * PIASTERS (1 EGP = 100 piasters, whole numbers). The rest of PayLink never sees them: it only sees the
 * domain records (BillInquiry, PaymentOrder, PaymentResult), which keep the v1 field names and EGP amounts.
 */
public final class ElectroCoV2Dtos {

    private ElectroCoV2Dtos() {
    }

    // ---- wire format (API v2) ----

    /** Response of GET /bills/{meterId}. (v1: meterNumber, customerName, amountDue, currency, billingPeriod, dueDate) */
    public record V2BillResponse(
            String meterId,
            String subscriberName,
            Long amountDuePiasters,
            String currencyCode,
            String period,
            String dueOn) {
    }

    /** Body of POST /payments. (v1: meterNumber, amount, reference) */
    public record V2PaymentRequest(
            String meterId,
            Long amountPiasters,
            String merchantRef) {
    }

    /** Response of POST /payments and GET /payments/{merchantRef}. (v1: status, transactionId, reference, meterNumber, amount, currency, paidAt) */
    public record V2PaymentResponse(
            String outcome,
            String electroTxnId,
            String merchantRef,
            String meterId,
            Long amountPiasters,
            String currencyCode,
            String settledAt) {
    }

    /** Body of every v2 error response. (v1: errorCode, message) */
    public record V2ErrorResponse(
            String code,
            String detail) {
    }

    // ---- domain format (what the rest of PayLink uses; same shape as v1, amounts in EGP) ----

    public record BillInquiry(
            String meterNumber,
            String customerName,
            BigDecimal amountDue,
            String currency,
            String billingPeriod,
            String dueDate) {
    }

    public record PaymentOrder(
            String meterNumber,
            BigDecimal amount,
            String reference) {
    }

    public record PaymentResult(
            String status,
            String transactionId,
            String reference,
            String meterNumber,
            BigDecimal amount,
            String currency,
            String paidAt) {
    }
}
