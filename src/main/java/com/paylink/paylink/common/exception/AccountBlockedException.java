package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when an operation targets or is initiated by a blocked or inactive account.
 */
public class AccountBlockedException extends PayLinkException {

	public AccountBlockedException(String message) {
		super(HttpStatus.FORBIDDEN, "ACCOUNT_BLOCKED", message);
	}
}
