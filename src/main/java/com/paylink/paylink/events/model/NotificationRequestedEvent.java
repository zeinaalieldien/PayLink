package com.paylink.paylink.events.model;

import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Explicit command/event published to request customer notification dispatch across SMS, Email, and Push.
 */
public record NotificationRequestedEvent(
		String eventId,
		String paymentReference,
		UUID customerId,
		String billerName,
		BigDecimal amount,
		String currency,
		PaymentLifecycleStatus status,
		String failureReason,
		Instant occurredAt
) {
}
