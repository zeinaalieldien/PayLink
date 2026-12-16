package com.paylink.paylink.pricing.entity;

/**
 * Strategy discriminator for dynamic fee calculation rules.
 */
public enum FeeStrategyType {
	FIXED,
	PERCENTAGE_MIN,
	TIERED_THRESHOLD,
	ZERO
}
