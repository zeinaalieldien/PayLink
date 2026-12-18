package com.paylink.paylink.notifications.entity;

/**
 * Payment notification event types matching payment lifecycle milestones (FR-26).
 */
public enum NotificationType {
	PAYMENT_COMPLETED,
	PAYMENT_FAILED,
	PAYMENT_PENDING,
	PAYMENT_UNKNOWN
}
