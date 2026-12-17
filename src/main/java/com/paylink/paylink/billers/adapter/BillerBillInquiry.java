package com.paylink.paylink.billers.adapter;

import java.math.BigDecimal;

/** Normalized bill information returned to PayLink in EGP. */
public record BillerBillInquiry(String customerIdentifier, String customerName,
                                BigDecimal amountDue, String currency,
                                String billingPeriod, String dueDate) { }
