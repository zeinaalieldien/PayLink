package com.paylink.paylink.reconciliation.entity;

/**
 * Discrepancy categories detected between PayLink payments and biller settlement records.
 */
public enum DiscrepancyType {
	MISSING_IN_PAYLINK,
	MISSING_IN_SETTLEMENT,
	AMOUNT_MISMATCH,
	STATUS_MISMATCH,
	DUPLICATE_SETTLEMENT_RECORD,
	INVALID_SETTLEMENT_RECORD
}
