package com.paylink.paylink.payment.fraud;

import com.paylink.paylink.common.exception.PayLinkException;
import org.springframework.http.HttpStatus;

/**
 * Thrown when pre-payment fraud checks reject a payment request.
 */
public class FraudCheckException extends PayLinkException {

	public FraudCheckException(String message) {
		super(HttpStatus.BAD_REQUEST, "FRAUD_CHECK_REJECTED", message);
	}
}
