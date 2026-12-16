package com.paylink.paylink.pricing.strategy;

import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Fee strategy charging one flat fee up to a threshold and a higher fee above it (e.g., Internet 2.00 <= 200, 4.00 > 200).
 */
@Component
public class TieredThresholdFeeStrategy implements FeeCalculationStrategy {

	@Override
	public FeeStrategyType supports() {
		return FeeStrategyType.TIERED_THRESHOLD;
	}

	@Override
	public BigDecimal calculateFee(BigDecimal amount, FeeRule rule) {
		BigDecimal threshold = rule.getThresholdAmount() != null ? rule.getThresholdAmount() : BigDecimal.ZERO;
		BigDecimal chosen = amount.compareTo(threshold) <= 0
				? rule.getFlatAmount()
				: rule.getAboveThresholdFee();
		return (chosen != null ? chosen : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
	}
}
