package com.paylink.paylink.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Base exception for PayLink domain and application rule violations.
 */
public abstract class PayLinkException extends RuntimeException {

	private final HttpStatus status;
	private final String errorCode;

	protected PayLinkException(HttpStatus status, String errorCode, String message) {
		super(message);
		this.status = status;
		this.errorCode = errorCode;
	}

	public HttpStatus getStatus() {
		return status;
	}

	public String getErrorCode() {
		return errorCode;
	}
}
