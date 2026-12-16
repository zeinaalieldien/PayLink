package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a transaction violates account tier, single-transaction, or agent daily limits.
 */
public class LimitExceededException extends PayLinkException {

	public LimitExceededException(String message) {
		super(HttpStatus.valueOf(422), "LIMIT_EXCEEDED", message);
	}
}
