
package com.paylink.paylink.payment.fraud;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;

import java.math.BigDecimal;

@Order(1)
@Component
public class HighAmountFraudRule implements FraudCheckRule {

    private final BigDecimal minimumAmount;
    private final BigDecimal maximumAmount;

    public HighAmountFraudRule(
            @Value("${paylink.payment.fraud.minimum-amount:5.00}")
            BigDecimal minimumAmount,

            @Value("${paylink.payment.fraud.maximum-amount:10000.00}")
            BigDecimal maximumAmount) {

        this.minimumAmount = minimumAmount;
        this.maximumAmount = maximumAmount;
    }

    @Override
    public String ruleName() {
        return "PAYMENT_AMOUNT_LIMIT";
    }

    @Override
    public void evaluate(FraudCheckContext context) {
        BigDecimal amount = context.amount();

        if (amount == null || amount.compareTo(minimumAmount) < 0) {
            throw new FraudCheckException(
                    "Payment amount must be at least " + minimumAmount + " EGP"
            );
        }

        if (amount.compareTo(maximumAmount) > 0) {
            throw new FraudCheckException(
                    "Payment amount cannot exceed " + maximumAmount + " EGP"
            );
        }
    }
}
