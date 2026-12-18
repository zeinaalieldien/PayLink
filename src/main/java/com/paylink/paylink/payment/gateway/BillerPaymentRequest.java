package com.paylink.paylink.payment.gateway;

import com.paylink.paylink.pricing.entity.ServiceCategory;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Command payload sent to Person 3's biller integration adapter.
 */
public record BillerPaymentRequest(
		UUID paymentId,
		String paymentReference,
		UUID billerId,
		String billerCode,
		UUID serviceId,
		String serviceCode,
		ServiceCategory serviceCategory,
		BigDecimal amount,
		Map<String, String> customerInputs
) {
}
