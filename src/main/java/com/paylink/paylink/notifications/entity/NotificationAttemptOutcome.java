package com.paylink.paylink.notifications.entity;

/**
 * Outcome recorded for an individual notification delivery attempt.
 */
public enum NotificationAttemptOutcome {
	DELIVERED,
	TRANSIENT_FAILURE,
	PERMANENT_FAILURE
}
