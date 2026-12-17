package com.paylink.paylink.billers.adapter;

import java.math.BigDecimal;

/** Normalized biller payment status. Asynchronous billers initially return ACCEPTED/PENDING. */
public record BillerPaymentResult(String status, String transactionId, String reference,
                                  String customerIdentifier, BigDecimal amount,
                                  String currency, String completedAt) { }
