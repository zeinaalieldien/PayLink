package com.paylink.paylink.notifications.template;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Shared null-safe value formatting helpers for notification templates.
 */
final class NotificationTemplateSupport {

	private NotificationTemplateSupport() {
	}

	static String safeCustomerName(NotificationTemplateData data) {
		return isBlank(data.customerName()) ? "Valued Customer" : data.customerName().trim();
	}

	static String safeBillerName(NotificationTemplateData data) {
		return isBlank(data.billerName()) ? "Biller" : data.billerName().trim();
	}

	static String safeReference(NotificationTemplateData data) {
		return isBlank(data.paymentReference()) ? "N/A" : data.paymentReference().trim();
	}

	static String safeCurrency(NotificationTemplateData data) {
		return isBlank(data.currency()) ? "EGP" : data.currency().trim().toUpperCase();
	}

	static String safeAmountWithCurrency(NotificationTemplateData data) {
		BigDecimal amount = data.amount() != null ? data.amount().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2);
		return amount.toPlainString() + " " + safeCurrency(data);
	}

	static String safeFailureReason(NotificationTemplateData data) {
		return isBlank(data.failureReason()) ? "Payment could not be completed by the biller" : data.failureReason().trim();
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
