package com.paylink.paylink.notifications.template;

import java.math.BigDecimal;

/**
 * Dynamic values passed to notification templates.
 */
public record NotificationTemplateData(
		String customerName,
		String paymentReference,
		String billerName,
		BigDecimal amount,
		String currency,
		String failureReason
) {
}
