package com.paylink.paylink.payment.gateway;

/**
 * Contract for dispatching bill payments and querying status from external biller integrations (Person 3, NFR-4).
 */
public interface BillerIntegrationGateway {

	BillerPaymentResult submitPayment(BillerPaymentRequest request);

	BillerPaymentResult queryPaymentStatus(String paymentReference, String billerReference);

	default BillerPaymentResult queryPaymentStatus(String billerCode, String paymentReference, String billerReference) {
		return queryPaymentStatus(paymentReference, billerReference);
	}

	default RetryCapability getRetryCapability(String billerCode) {
		return RetryCapability.STATUS_INQUIRY;
	}
}
