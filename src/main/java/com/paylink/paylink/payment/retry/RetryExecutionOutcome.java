package com.paylink.paylink.payment.retry;

/**
 * Outcome of executing a {@link PaymentRetryCommand}.
 */
public enum RetryExecutionOutcome {
	RESOLVED_COMPLETED,
	RESOLVED_FAILED,
	STILL_UNKNOWN_RESCHEDULED,
	ESCALATED_MAX_RETRIES,
	ESCALATED_UNSUPPORTED,
	SKIPPED_CONCURRENT,
	SKIPPED_NOT_UNKNOWN,
	SKIPPED_ESCALATED
}
