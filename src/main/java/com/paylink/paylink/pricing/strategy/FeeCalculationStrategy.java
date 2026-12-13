package com.paylink.paylink.pricing.strategy;

import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;

import java.math.BigDecimal;

/**
 * Strategy pattern interface for extensible service fee calculation.
 */
public interface FeeCalculationStrategy {

	FeeStrategyType supports();

	BigDecimal calculateFee(BigDecimal amount, FeeRule rule);
}
