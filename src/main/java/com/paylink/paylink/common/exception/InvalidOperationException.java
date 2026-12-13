package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an operation violates state rules (e.g., refunding an UNKNOWN payment).
 */
public class InvalidOperationException extends PayLinkException {

	public InvalidOperationException(String message) {
		super(HttpStatus.BAD_REQUEST, "INVALID_OPERATION", message);
	}
}
