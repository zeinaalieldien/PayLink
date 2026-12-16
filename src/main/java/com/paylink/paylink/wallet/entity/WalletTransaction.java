package com.paylink.paylink.wallet.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Persisted wallet movement record linked to double-entry ledger rows.
 */
@Entity
@Table(name = "wallet_transactions")
public class WalletTransaction {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "tx_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID txId;

	@Enumerated(EnumType.STRING)
	@Column(name = "tx_type", nullable = false, length = 30)
	private WalletTransactionType txType;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "source_wallet_id", nullable = false)
	private Wallet sourceWallet;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "target_wallet_id", nullable = false)
	private Wallet targetWallet;

	@Column(name = "amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(name = "reference_id", length = 100)
	private String referenceId;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private WalletTransactionStatus status;

	@Column(name = "idempotency_key", length = 120)
	private String idempotencyKey;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@PrePersist
	void prePersist() {
		if (createdAt == null) {
			createdAt = Instant.now();
		}
	}

	public UUID getTxId() {
		return txId;
	}

	public void setTxId(UUID txId) {
		this.txId = txId;
	}

	public WalletTransactionType getTxType() {
		return txType;
	}

	public void setTxType(WalletTransactionType txType) {
		this.txType = txType;
	}

	public Wallet getSourceWallet() {
		return sourceWallet;
	}

	public void setSourceWallet(Wallet sourceWallet) {
		this.sourceWallet = sourceWallet;
	}

	public Wallet getTargetWallet() {
		return targetWallet;
	}

	public void setTargetWallet(Wallet targetWallet) {
		this.targetWallet = targetWallet;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public String getReferenceId() {
		return referenceId;
	}

	public void setReferenceId(String referenceId) {
		this.referenceId = referenceId;
	}

	public WalletTransactionStatus getStatus() {
		return status;
	}

	public void setStatus(WalletTransactionStatus status) {
		this.status = status;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public void setIdempotencyKey(String idempotencyKey) {
		this.idempotencyKey = idempotencyKey;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}
}
