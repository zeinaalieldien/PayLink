package com.paylink.paylink.pricing.strategy;

import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Fee strategy for free operations (e.g., P2P, Top-Up, Cash-In, Cash-Out initially).
 */
@Component
public class ZeroFeeStrategy implements FeeCalculationStrategy {

	@Override
	public FeeStrategyType supports() {
		return FeeStrategyType.ZERO;
	}

	@Override
	public BigDecimal calculateFee(BigDecimal amount, FeeRule rule) {
		return new BigDecimal("0.00");
	}
}
