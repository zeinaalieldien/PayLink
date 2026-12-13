package com.paylink.paylink.wallet.entity;

/**
 * Wallet classification including user, agent float, and system clearing accounts.
 */
public enum WalletType {
	CUSTOMER,
	AGENT_FLOAT,
	SYS_TOPUP_CLEARING,
	SYS_BILLER_SETTLEMENT,
	SYS_FEE_REVENUE,
	SYS_COMMISSION_EXPENSE;

	public boolean isSystemWallet() {
		return name().startsWith("SYS_");
	}
}
