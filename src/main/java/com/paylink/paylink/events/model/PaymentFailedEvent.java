package com.paylink.paylink.events.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Integration event published when a bill payment fails or is rejected by a biller (FR-19, FR-26).
 */
public record PaymentFailedEvent(
		String eventId,
		UUID paymentId,
		String paymentReference,
		UUID customerId,
		UUID billerId,
		String billerName,
		BigDecimal amount,
		BigDecimal feeAmount,
		BigDecimal totalAmount,
		String currency,
		String reason,
		boolean refunded,
		Instant occurredAt
) {
}
