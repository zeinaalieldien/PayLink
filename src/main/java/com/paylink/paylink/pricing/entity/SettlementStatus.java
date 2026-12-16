package com.paylink.paylink.pricing.entity;

/**
 * Payment settlement outcomes governing whether an agent commission may be credited.
 */
public enum SettlementStatus {
	SUCCEEDED,
	FAILED,
	UNKNOWN,
	REJECTED
}
