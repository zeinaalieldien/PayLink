package com.paylink.paylink.pricing.strategy;

import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Fee strategy charging a fixed amount (e.g., Electricity and Water 2.50 EGP).
 */
@Component
public class FixedFeeStrategy implements FeeCalculationStrategy {

	@Override
	public FeeStrategyType supports() {
		return FeeStrategyType.FIXED;
	}

	@Override
	public BigDecimal calculateFee(BigDecimal amount, FeeRule rule) {
		BigDecimal flat = rule.getFlatAmount() != null ? rule.getFlatAmount() : BigDecimal.ZERO;
		return flat.setScale(2, RoundingMode.HALF_UP);
	}
}
