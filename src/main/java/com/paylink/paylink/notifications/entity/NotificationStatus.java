package com.paylink.paylink.notifications.entity;

/**
 * Delivery lifecycle status for a persisted notification record (FR-23, FR-26).
 */
public enum NotificationStatus {
	PENDING,
	DELIVERED,
	RETRY_SCHEDULED,
	UNDELIVERED
}
