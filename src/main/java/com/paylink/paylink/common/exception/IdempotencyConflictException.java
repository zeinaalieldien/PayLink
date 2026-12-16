package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an Idempotency-Key is reused with a mismatched payload or while another request is in flight.
 */
public class IdempotencyConflictException extends PayLinkException {

	public IdempotencyConflictException(String message) {
		super(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", message);
	}
}
