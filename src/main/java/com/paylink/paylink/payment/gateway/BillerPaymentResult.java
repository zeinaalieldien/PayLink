package com.paylink.paylink.payment.gateway;

/**
 * Normalized response returned by external biller integrations.
 */
public record BillerPaymentResult(
		BillerOutcome outcome,
		String billerReference,
		String message
) {
	public enum BillerOutcome {
		SUCCEEDED,
		FAILED,
		TIMEOUT_OR_UNKNOWN
	}

	public static BillerPaymentResult succeeded(String billerReference, String message) {
		return new BillerPaymentResult(BillerOutcome.SUCCEEDED, billerReference, message);
	}

	public static BillerPaymentResult failed(String billerReference, String message) {
		return new BillerPaymentResult(BillerOutcome.FAILED, billerReference, message);
	}

	public static BillerPaymentResult timeoutOrUnknown(String billerReference, String message) {
		return new BillerPaymentResult(BillerOutcome.TIMEOUT_OR_UNKNOWN, billerReference, message);
	}
}
