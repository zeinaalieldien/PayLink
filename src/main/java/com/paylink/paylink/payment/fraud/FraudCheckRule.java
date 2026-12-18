package com.paylink.paylink.payment.fraud;

/**
 * Pluggable pre-payment fraud rule evaluated before holding funds or contacting a biller.
 */
public interface FraudCheckRule {

	String ruleName();

	void evaluate(FraudCheckContext context);
}
