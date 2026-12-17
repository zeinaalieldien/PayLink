package com.paylink.paylink.payment.fraud;

import com.paylink.paylink.payment.service.PaymentAttemptResult;
import com.paylink.paylink.payment.service.PaymentAttemptService;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;

@Order(2)
@Component
public class VelocityFraudRule implements FraudCheckRule {

    private final PaymentAttemptService attemptService;

    public VelocityFraudRule(PaymentAttemptService attemptService) {
        this.attemptService = attemptService;
    }

    @Override
    public String ruleName() {
        return "VELOCITY_LIMIT";
    }

    @Override
    public void evaluate(FraudCheckContext context) {

        PaymentAttemptResult result = attemptService.registerAttempt(
                context.customerId(),
                context.idempotencyKey()
        );

        if (result == PaymentAttemptResult.BLOCKED) {
            throw new FraudCheckException(
                    "Too many payment attempts. Your account is temporarily blocked for 10 minutes."
            );
        }
    }
}