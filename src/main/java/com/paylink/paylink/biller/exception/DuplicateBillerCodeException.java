package com.paylink.paylink.biller.exception;

import com.paylink.paylink.common.exception.PayLinkException;
import org.springframework.http.HttpStatus;

/**
 * Thrown when attempting to create or rename a biller using a code that already exists.
 */
public class DuplicateBillerCodeException extends PayLinkException {

	public DuplicateBillerCodeException(String message) {
		super(HttpStatus.CONFLICT, "DUPLICATE_BILLER_CODE", message);
	}
}
