package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a wallet lacks sufficient available balance or float for an operation.
 */
public class InsufficientFundsException extends PayLinkException {

	public InsufficientFundsException(String message) {
		super(HttpStatus.valueOf(422), "INSUFFICIENT_FUNDS", message);
	}
}
