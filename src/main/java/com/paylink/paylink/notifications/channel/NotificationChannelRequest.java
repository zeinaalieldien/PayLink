package com.paylink.paylink.notifications.channel;

import java.util.UUID;

/**
 * Normalized dispatch payload passed to a NotificationChannelAdapter.
 */
public record NotificationChannelRequest(
		UUID notificationId,
		UUID customerId,
		String paymentReference,
		String recipient,
		String subject,
		String body
) {
}
