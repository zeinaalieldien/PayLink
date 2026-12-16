package com.paylink.paylink.pricing.strategy;

import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Fee strategy charging a percentage with a minimum floor (e.g., Mobile 1.5%, minimum 1.00 EGP).
 */
@Component
public class PercentageMinFeeStrategy implements FeeCalculationStrategy {

	private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

	@Override
	public FeeStrategyType supports() {
		return FeeStrategyType.PERCENTAGE_MIN;
	}

	@Override
	public BigDecimal calculateFee(BigDecimal amount, FeeRule rule) {
		BigDecimal rate = rule.getRatePercent() != null ? rule.getRatePercent() : BigDecimal.ZERO;
		BigDecimal calculated = amount.multiply(rate)
				.divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
		BigDecimal minFee = rule.getMinFee() != null ? rule.getMinFee().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
		return calculated.compareTo(minFee) < 0 ? minFee : calculated;
	}
}
