package com.paylink.paylink.payment.fraud;

import com.paylink.paylink.audit.AuditService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Evaluates all configured {@link FraudCheckRule} checks prior to reserving wallet funds.
 */
@Service
public class FraudCheckService {

	private final List<FraudCheckRule> rules;
	private final AuditService auditService;

	public FraudCheckService(List<FraudCheckRule> rules, AuditService auditService) {
		this.rules = rules;
		this.auditService = auditService;
	}

	public void checkPayment(FraudCheckContext context) {
		for (FraudCheckRule rule : rules) {
			try {
				rule.evaluate(context);
			} catch (FraudCheckException ex) {
				auditService.record(
						context.customerId(),
						"PAYMENT_FRAUD_REJECTED",
						"FRAUD_CHECK",
						context.serviceId().toString(),
						"Rule " + rule.ruleName() + ": " + ex.getMessage()
				);
				throw ex;
			}
		}
	}
}
