package com.paylink.paylink.notifications.event;

import com.paylink.paylink.notifications.entity.NotificationChannel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Event-driven integration contract published when a payment transitions to a notifiable state
 * (COMPLETED, FAILED, PENDING, or UNKNOWN).
 */
public record PaymentStatusChangedEvent(
		String paymentReference,
		UUID customerId,
		String customerName,
		String customerEmail,
		String customerPhone,
		String billerName,
		BigDecimal amount,
		String currency,
		PaymentLifecycleStatus status,
		String failureReason,
		Set<NotificationChannel> channels,
		Instant occurredAt
) {

	public static PaymentStatusChangedEvent of(
			String paymentReference,
			UUID customerId,
			String billerName,
			BigDecimal amount,
			String currency,
			PaymentLifecycleStatus status,
			String failureReason
	) {
		return new PaymentStatusChangedEvent(
				paymentReference,
				customerId,
				null,
				null,
				null,
				billerName,
				amount,
				currency,
				status,
				failureReason,
				null,
				Instant.now()
		);
	}
}
