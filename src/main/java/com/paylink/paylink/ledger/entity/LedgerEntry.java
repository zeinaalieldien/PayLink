package com.paylink.paylink.ledger.entity;

import com.paylink.paylink.wallet.entity.Wallet;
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
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Immutable double-entry ledger record mapped to LEDGER_ENTRIES (FR-5, NFR-1, NFR-5).
 */
@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "entry_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID entryId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "journal_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID journalId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "wallet_id", nullable = false, updatable = false) //FK to wallet table 
	private Wallet wallet;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "wallet_transaction_id", updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID walletTransactionId;

	@Column(name = "reference_id", updatable = false, length = 100)
	private String referenceId;

	@Enumerated(EnumType.STRING)
	@Column(name = "direction", nullable = false, updatable = false, length = 10)
	private LedgerDirection direction;

	@Enumerated(EnumType.STRING)
	@Column(name = "entry_type", nullable = false, updatable = false, length = 40)
	private LedgerEntryType entryType;

	@Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(name = "available_after", nullable = false, updatable = false, precision = 19, scale = 2)
	private BigDecimal availableAfter;

	@Column(name = "held_after", nullable = false, updatable = false, precision = 19, scale = 2)
	private BigDecimal heldAfter;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@PrePersist //before saving 
	void prePersist() {
		if (createdAt == null) {
			createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
	}

//immutable so no update or remove so we throw error 
	@PreUpdate
	@PreRemove
	void preventMutation() {
		throw new IllegalStateException("Ledger entries are immutable and cannot be updated or deleted");
	}

	public UUID getEntryId() {
		return entryId;
	}

	public void setEntryId(UUID entryId) {
		this.entryId = entryId;
	}

	public UUID getJournalId() {
		return journalId;
	}

	public void setJournalId(UUID journalId) {
		this.journalId = journalId;
	}

	public Wallet getWallet() {
		return wallet;
	}

	public void setWallet(Wallet wallet) {
		this.wallet = wallet;
	}

	public UUID getWalletTransactionId() {
		return walletTransactionId;
	}

	public void setWalletTransactionId(UUID walletTransactionId) {
		this.walletTransactionId = walletTransactionId;
	}

	public String getReferenceId() {
		return referenceId;
	}

	public void setReferenceId(String referenceId) {
		this.referenceId = referenceId;
	}

	public LedgerDirection getDirection() {
		return direction;
	}

	public void setDirection(LedgerDirection direction) {
		this.direction = direction;
	}

	public LedgerEntryType getEntryType() {
		return entryType;
	}

	public void setEntryType(LedgerEntryType entryType) {
		this.entryType = entryType;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public BigDecimal getAvailableAfter() {
		return availableAfter;
	}

	public void setAvailableAfter(BigDecimal availableAfter) {
		this.availableAfter = availableAfter;
	}

	public BigDecimal getHeldAfter() {
		return heldAfter;
	}

	public void setHeldAfter(BigDecimal heldAfter) {
		this.heldAfter = heldAfter;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}
}
