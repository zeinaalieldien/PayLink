package com.paylink.paylink.wallet.entity;

/**
 * Wallet operation types recorded in wallet_transactions.
 */
public enum WalletTransactionType {
	TOP_UP,
	P2P_TRANSFER,
	CASH_IN,
	CASH_OUT,
	HOLD,
	RELEASE_HOLD,
	SETTLE_CAPTURE,
	COMMISSION_CREDIT,
	REFUND
}
