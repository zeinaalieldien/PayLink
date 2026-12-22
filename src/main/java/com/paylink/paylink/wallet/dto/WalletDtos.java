package com.paylink.paylink.wallet.dto;

import com.paylink.paylink.ledger.entity.LedgerDirection;
import com.paylink.paylink.ledger.entity.LedgerEntryType;
import com.paylink.paylink.wallet.entity.WalletStatus;
import com.paylink.paylink.wallet.entity.WalletTransactionStatus;
import com.paylink.paylink.wallet.entity.WalletTransactionType;
import com.paylink.paylink.wallet.entity.WalletType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class WalletDtos {

	private WalletDtos() {
	}

	public record WalletBalanceResponse(
			UUID walletId,
			UUID userId,
			WalletType walletType,
			BigDecimal availableBalance,
			BigDecimal heldBalance,
			BigDecimal totalBalance,
			String currency,
			WalletStatus status
	) {
	}

	public record TopUpRequest(
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@Size(max = 100)
			String cardReference
	) {
	}

	public record P2PTransferRequest(
			@NotNull(message = "Recipient user ID is required")
			UUID recipientUserId,
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@Size(max = 100)
			String referenceId
	) {
	}

	public record AgentCashRequest( //cash-in & cash-out
			@NotNull(message = "Customer user ID is required")
			UUID customerUserId,
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@Size(max = 100)
			String referenceId
	) {
	}

	public record HoldRequest(
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@NotBlank(message = "Operation referenceId is required")
			@Size(max = 100)
			String referenceId
	) {
	}

	public record HoldResolutionRequest( //release & settle holds
			@NotNull(message = "Wallet ID is required")
			UUID walletId,
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@NotBlank(message = "Operation referenceId is required")
			@Size(max = 100)
			String referenceId,
			@Size(max = 255)
			String reason
	) {
	}

	public record SupportRefundRequest(
			@NotNull(message = "Customer user ID is required")
			UUID customerUserId,
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@NotBlank(message = "Operation referenceId is required")
			@Size(max = 100)
			String referenceId,
			@NotBlank(message = "Refund reason is required")
			@Size(max = 500)
			String reason
	) {
	}

	public record WalletOperationResponse(
			UUID transactionId,
			WalletTransactionType transactionType,
			UUID sourceWalletId,
			UUID targetWalletId,
			BigDecimal amount,
			String referenceId,
			WalletTransactionStatus status,
			BigDecimal availableBalanceAfter,
			BigDecimal heldBalanceAfter,
			Instant createdAt
	) {
	}

	public record LedgerEntryResponse(
			UUID entryId,
			UUID journalId,
			UUID walletId,
			UUID walletTransactionId,
			String referenceId,
			LedgerDirection direction,
			LedgerEntryType entryType,
			BigDecimal amount,
			BigDecimal availableAfter,
			BigDecimal heldAfter,
			Instant createdAt
	) {
	}
}
