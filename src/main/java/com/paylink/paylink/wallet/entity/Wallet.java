package com.paylink.paylink.wallet.entity;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.common.exception.InvalidOperationException;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Wallet entity separating availableBalance and heldBalance (NFR-1).
 */
@Entity
@Table(name = "wallets")
public class Wallet {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "wallet_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID walletId;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id")
	private User user;

	@Enumerated(EnumType.STRING)
	@Column(name = "wallet_type", nullable = false, length = 30)
	private WalletType walletType;

	@Column(name = "owner_key", nullable = false, unique = true, length = 64)
	private String ownerKey;

	@Column(name = "available_balance", nullable = false, precision = 19, scale = 2)
	private BigDecimal availableBalance = BigDecimal.ZERO;

	@Column(name = "held_balance", nullable = false, precision = 19, scale = 2)
	private BigDecimal heldBalance = BigDecimal.ZERO;

	@Column(name = "currency", nullable = false, length = 10)
	private String currency = "EGP";

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private WalletStatus status = WalletStatus.ACTIVE;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@PrePersist
	@PreUpdate
	void touchUpdatedAt() {
		updatedAt = Instant.now();
		if (availableBalance == null) {
			availableBalance = BigDecimal.ZERO;
		}
		if (heldBalance == null) {
			heldBalance = BigDecimal.ZERO;
		}
	}

	public static String ownerKeyForUser(UUID userId, WalletType type) {
		return userId + ":" + type.name();
	}

	public static String ownerKeyForSystem(WalletType type) {
		return "SYSTEM:" + type.name();
	}

	public void creditAvailable(BigDecimal amount) {
		requirePositive(amount);
		requireActive();
		availableBalance = availableBalance.add(amount);
	}

	public void debitAvailable(BigDecimal amount) {
		requirePositive(amount);
		requireActive();
		if (!walletType.isSystemWallet() && availableBalance.compareTo(amount) < 0) {
			throw new InsufficientFundsException("Insufficient available wallet balance");
		}
		availableBalance = availableBalance.subtract(amount);
	}

	public void holdFunds(BigDecimal amount) {
		requirePositive(amount);
		requireActive();
		if (availableBalance.compareTo(amount) < 0) {
			throw new InsufficientFundsException("Insufficient available balance to hold funds");
		}
		availableBalance = availableBalance.subtract(amount);
		heldBalance = heldBalance.add(amount);
	}

	public void releaseHold(BigDecimal amount) {
		requirePositive(amount);
		requireActive();
		if (heldBalance.compareTo(amount) < 0) {
			throw new InvalidOperationException("Insufficient held balance to release");
		}
		heldBalance = heldBalance.subtract(amount);
		availableBalance = availableBalance.add(amount);
	}

	public void captureHeldFunds(BigDecimal amount) {
		requirePositive(amount);
		requireActive();
		if (heldBalance.compareTo(amount) < 0) {
			throw new InvalidOperationException("Insufficient held balance to capture");
		}
		heldBalance = heldBalance.subtract(amount);
	}

	public BigDecimal getTotalBalance() {
		return availableBalance.add(heldBalance);
	}

	private void requirePositive(BigDecimal amount) {
		if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Amount must be positive");
		}
	}

	private void requireActive() {
		if (status != WalletStatus.ACTIVE) {
			throw new InvalidOperationException("Wallet is not active");
		}
	}

	public UUID getWalletId() {
		return walletId;
	}

	public void setWalletId(UUID walletId) {
		this.walletId = walletId;
	}

	public User getUser() {
		return user;
	}

	public void setUser(User user) {
		this.user = user;
	}

	public WalletType getWalletType() {
		return walletType;
	}

	public void setWalletType(WalletType walletType) {
		this.walletType = walletType;
	}

	public String getOwnerKey() {
		return ownerKey;
	}

	public void setOwnerKey(String ownerKey) {
		this.ownerKey = ownerKey;
	}

	public BigDecimal getAvailableBalance() {
		return availableBalance;
	}

	public void setAvailableBalance(BigDecimal availableBalance) {
		this.availableBalance = availableBalance;
	}

	public BigDecimal getHeldBalance() {
		return heldBalance;
	}

	public void setHeldBalance(BigDecimal heldBalance) {
		this.heldBalance = heldBalance;
	}

	public String getCurrency() {
		return currency;
	}

	public void setCurrency(String currency) {
		this.currency = currency;
	}

	public WalletStatus getStatus() {
		return status;
	}

	public void setStatus(WalletStatus status) {
		this.status = status;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void setUpdatedAt(Instant updatedAt) {
		this.updatedAt = updatedAt;
	}
}
