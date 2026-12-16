package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an operation requires a VERIFIED account (such as Agent Cash-In under FR-14).
 */
public class UnverifiedAccountException extends PayLinkException {

	public UnverifiedAccountException(String message) {
		super(HttpStatus.FORBIDDEN, "ACCOUNT_UNVERIFIED", message);
	}
}
