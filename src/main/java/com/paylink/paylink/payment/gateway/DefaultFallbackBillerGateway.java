package com.paylink.paylink.payment.gateway;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Fallback placeholder used only when Person 3 has not yet registered a concrete {@link BillerIntegrationGateway} bean.
 * Returns TIMEOUT_OR_UNKNOWN so held funds are safely preserved rather than falsely settled or released.
 */
@Component
@ConditionalOnMissingBean(BillerIntegrationGateway.class)
public class DefaultFallbackBillerGateway implements BillerIntegrationGateway {

	@Override
	public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
		return BillerPaymentResult.timeoutOrUnknown(null, "Biller integration adapter unavailable");
	}

	@Override
	public BillerPaymentResult queryPaymentStatus(String paymentReference, String billerReference) {
		return BillerPaymentResult.timeoutOrUnknown(billerReference, "Biller integration adapter unavailable");
	}
}
