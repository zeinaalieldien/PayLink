package com.paylink.paylink.notifications.event;

import com.paylink.paylink.notifications.entity.NotificationType;

/**
 * Payment lifecycle outcomes relevant to customer notifications.
 */
public enum PaymentLifecycleStatus {
	COMPLETED(NotificationType.PAYMENT_COMPLETED),
	FAILED(NotificationType.PAYMENT_FAILED),
	PENDING(NotificationType.PAYMENT_PENDING),
	UNKNOWN(NotificationType.PAYMENT_UNKNOWN);

	private final NotificationType notificationType;

	PaymentLifecycleStatus(NotificationType notificationType) {
		this.notificationType = notificationType;
	}

	public NotificationType toNotificationType() {
		return notificationType;
	}
}
