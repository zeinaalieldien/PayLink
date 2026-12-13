package com.paylink.paylink.account.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Admin-configurable account tier limits (BASIC and VERIFIED).
 */
@Entity
@Table(name = "account_tier_limits")
public class AccountTierLimit {

	@Id
	@Enumerated(EnumType.STRING)
	@Column(name = "tier_level", nullable = false, length = 20)
	private VerificationLevel tierLevel;

	@Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
	private BigDecimal dailyLimit;

	@Column(name = "min_transaction_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal minTransactionAmount;

	@Column(name = "max_transaction_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal maxTransactionAmount;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@PrePersist
	@PreUpdate
	void touchUpdatedAt() {
		updatedAt = Instant.now();
	}

	public VerificationLevel getTierLevel() {
		return tierLevel;
	}

	public void setTierLevel(VerificationLevel tierLevel) {
		this.tierLevel = tierLevel;
	}

	public BigDecimal getDailyLimit() {
		return dailyLimit;
	}

	public void setDailyLimit(BigDecimal dailyLimit) {
		this.dailyLimit = dailyLimit;
	}

	public BigDecimal getMinTransactionAmount() {
		return minTransactionAmount;
	}

	public void setMinTransactionAmount(BigDecimal minTransactionAmount) {
		this.minTransactionAmount = minTransactionAmount;
	}

	public BigDecimal getMaxTransactionAmount() {
		return maxTransactionAmount;
	}

	public void setMaxTransactionAmount(BigDecimal maxTransactionAmount) {
		this.maxTransactionAmount = maxTransactionAmount;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void setUpdatedAt(Instant updatedAt) {
		this.updatedAt = updatedAt;
	}
}
