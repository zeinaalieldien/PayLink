package com.paylink.paylink.payment.gateway;

/**
 * Describes how a biller integration supports resolving payments whose outcome is {@code UNKNOWN}.
 */
public enum RetryCapability {
	/** Biller exposes a safe read-only status lookup endpoint by payment reference. */
	STATUS_INQUIRY,
	/** Biller explicitly documents idempotent payment resubmission using the same payment reference. */
	IDEMPOTENT_RESUBMISSION,
	/** Biller supports neither safe status lookup nor documented idempotent resubmission. */
	UNSUPPORTED
}
