package com.paylink.paylink.payment.entity;

/**
 * Lifecycle states of a PayLink bill payment.
 */
public enum PaymentStatus {
	INITIATED,
	FUNDS_HELD,
	SENT_TO_BILLER,
	COMPLETED,
	FAILED,
	UNKNOWN,
	REJECTED,
	REFUNDED
}
