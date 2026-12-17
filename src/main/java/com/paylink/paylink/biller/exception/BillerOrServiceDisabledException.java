package com.paylink.paylink.biller.exception;

import com.paylink.paylink.common.exception.PayLinkException;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a customer attempts to access or pay through a disabled biller or service.
 */
public class BillerOrServiceDisabledException extends PayLinkException {

	public BillerOrServiceDisabledException(String message) {
		super(HttpStatus.BAD_REQUEST, "BILLER_OR_SERVICE_DISABLED", message);
	}
}
