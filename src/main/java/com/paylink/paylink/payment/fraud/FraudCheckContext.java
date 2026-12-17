package com.paylink.paylink.payment.fraud;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Input context evaluated by {@link FraudCheckRule} implementations before funds are held.
 */
public record FraudCheckContext(
		UUID customerId,
		UUID billerId,
		UUID serviceId,
		BigDecimal amount,
		BigDecimal totalAmount,
		Map<String, String> customerInputs
) {
}
