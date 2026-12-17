package com.paylink.paylink.payment.fraud;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Rejects abnormally high payment amounts exceeding the configured fraud ceiling.
 */
@Component
public class HighAmountFraudRule implements FraudCheckRule {

	private final BigDecimal maxAllowedTotalAmount;

	public HighAmountFraudRule(
			@Value("${paylink.payment.fraud.max-total-amount:50000.00}") BigDecimal maxAllowedTotalAmount
	) {
		this.maxAllowedTotalAmount = maxAllowedTotalAmount;
	}

	@Override
	public String ruleName() {
		return "HIGH_AMOUNT_THRESHOLD";
	}

	@Override
	public void evaluate(FraudCheckContext context) {
		if (context.totalAmount() != null && context.totalAmount().compareTo(maxAllowedTotalAmount) > 0) {
			throw new FraudCheckException(
					"Payment total " + context.totalAmount() + " EGP exceeds fraud limit of "
							+ maxAllowedTotalAmount + " EGP"
			);
		}
	}
}
