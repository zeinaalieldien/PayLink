package com.paylink.paylink.reconciliation.entity;

/**
 * Overall outcome status of a reconciliation run.
 */
public enum ReconciliationStatus {
	MATCHED,
	DISCREPANCIES_FOUND,
	EMPTY
}
