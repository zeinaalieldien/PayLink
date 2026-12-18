package com.paylink.paylink.payment.event;

import com.paylink.paylink.payment.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published whenever a payment enters or transitions to a new lifecycle state (FR-26).
 */
public record PaymentStatusChangedEvent(
		UUID paymentId,
		String paymentReference,
		UUID customerId,
		PaymentStatus oldStatus,
		PaymentStatus newStatus,
		BigDecimal totalAmount,
		String billerReference,
		String reason,
		Instant occurredAt
) {
}
