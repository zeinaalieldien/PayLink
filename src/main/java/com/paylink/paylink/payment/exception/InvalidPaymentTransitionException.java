package com.paylink.paylink.payment.exception;

import com.paylink.paylink.common.exception.PayLinkException;
import org.springframework.http.HttpStatus;

/**
 * Thrown when a requested payment lifecycle state transition is not permitted.
 */
public class InvalidPaymentTransitionException extends PayLinkException {

	public InvalidPaymentTransitionException(String message) {
		super(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_TRANSITION", message);
	}
}
