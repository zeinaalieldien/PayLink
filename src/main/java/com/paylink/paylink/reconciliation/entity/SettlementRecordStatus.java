package com.paylink.paylink.reconciliation.entity;

/**
 * Normalized transaction status parsed from a biller settlement file record.
 */
public enum SettlementRecordStatus {
	COMPLETED,
	FAILED,
	PENDING
}
