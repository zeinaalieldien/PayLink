package com.paylink.paylink.events.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Integration event published when a bill payment completes and settles (FR-26).
 */
public record PaymentCompletedEvent(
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
		String billerReference,
		Instant occurredAt
) {
}
