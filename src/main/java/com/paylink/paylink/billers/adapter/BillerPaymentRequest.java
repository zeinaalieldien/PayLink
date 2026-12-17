package com.paylink.paylink.billers.adapter;

import java.math.BigDecimal;

/** Normalized request. Amounts are always expressed in EGP inside PayLink. */
public record BillerPaymentRequest(String customerIdentifier, BigDecimal amount,
                                   String reference, String callbackUrl) { }
