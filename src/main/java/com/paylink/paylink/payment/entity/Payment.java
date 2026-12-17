package com.paylink.paylink.payment.entity;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.payment.state.PaymentStateRegistry;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * Payment aggregate representing a customer bill payment and its lifecycle state (FR-9, FR-11, FR-13).
 */
@Entity
@Table(name = "payments")
public class Payment {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "payment_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID paymentId;

	@Column(name = "payment_reference", nullable = false, unique = true, length = 100)
	private String paymentReference;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "customer_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID customerId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "wallet_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID walletId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "biller_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID billerId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "service_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID serviceId;

	@Column(name = "amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(name = "fee_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal feeAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

	@Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal totalAmount;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 30)
	private PaymentStatus status = PaymentStatus.INITIATED;

	@Column(name = "idempotency_key", nullable = false, length = 120)
	private String idempotencyKey;


	@Column(name = "request_hash", length = 64)

	private String requestHash;

	@Column(name = "biller_reference", length = 120)
	private String billerReference;

	@Column(name = "failure_reason", length = 500)
	private String failureReason;

	@Column(name = "timed_out_at")
	private Instant timedOutAt;

	@Column(name = "funds_held", nullable = false)
	private boolean fundsHeld = false;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "hold_transaction_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID holdTransactionId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "settle_transaction_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID settleTransactionId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "release_transaction_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID releaseTransactionId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "refund_transaction_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID refundTransactionId;

	@Column(name = "retry_count", nullable = false)
	private int retryCount = 0;

	@Column(name = "last_retry_at")
	private Instant lastRetryAt;

	@Column(name = "next_retry_at")
	private Instant nextRetryAt;

	@Column(name = "retry_lease_until")
	private Instant retryLeaseUntil;

	@Column(name = "reconciliation_required", nullable = false)
	private boolean reconciliationRequired = false;

	@Column(name = "escalated_at")
	private Instant escalatedAt;

	@Version
	@Column(name = "version", nullable = false)
	private long version = 0L;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Payment() {
	}

	/**
	 * Factory creating a new payment in {@link PaymentStatus#INITIATED}.
	 */
	public static Payment create(
			UUID customerId,
			UUID billerId,
			UUID serviceId,
			BigDecimal amount,
			BigDecimal feeAmount,
			String idempotencyKey,
                String requestHash
	) {
		if (customerId == null || billerId == null || serviceId == null) {
			throw new InvalidOperationException("customerId, billerId, and serviceId are required");
		}
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			throw new InvalidOperationException("Idempotency-Key is required");
		}
                if (requestHash == null || !requestHash.matches("[a-fA-F0-9]{64}")) {
                        throw new InvalidOperationException("A valid SHA-256 request hash is required");
                }
		if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Payment amount must be positive");
		}
		BigDecimal normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP);
		BigDecimal normalizedFee = (feeAmount != null ? feeAmount : BigDecimal.ZERO)
				.setScale(2, RoundingMode.HALF_UP);
		if (normalizedFee.compareTo(BigDecimal.ZERO) < 0) {
			throw new InvalidOperationException("Fee amount cannot be negative");
		}

		Payment payment = new Payment();
		payment.paymentReference = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
		payment.customerId = customerId;
		payment.billerId = billerId;
		payment.serviceId = serviceId;
		payment.amount = normalizedAmount;
		payment.feeAmount = normalizedFee;
		payment.totalAmount = normalizedAmount.add(normalizedFee);
		payment.status = PaymentStatus.INITIATED;
		payment.idempotencyKey = idempotencyKey.trim();
                payment.requestHash = requestHash.toLowerCase();
		payment.fundsHeld = false;
		payment.retryCount = 0;
		return payment;
	}

	@PrePersist
	void prePersist() {
		Instant now = Instant.now();
		if (createdAt == null) {
			createdAt = now;
		}
		updatedAt = now;
		if (status == null) {
			status = PaymentStatus.INITIATED;
		}
		if (feeAmount == null) {
			feeAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
		}
		if (totalAmount == null && amount != null) {
			totalAmount = amount.add(feeAmount);
		}
	}

	@PreUpdate
	void preUpdate() {
		updatedAt = Instant.now();
	}

	public boolean canTransitionTo(PaymentStatus targetStatus) {
		return PaymentStateRegistry.forStatus(this.status).canTransitionTo(targetStatus);
	}

	/**
	 * Transitions to FUNDS_HELD after wallet hold confirmation; returns false if already FUNDS_HELD.
	 */
	public boolean markFundsHeld(UUID walletId, UUID holdTransactionId) {
		if (this.status == PaymentStatus.FUNDS_HELD) {
			return false;
		}
		UUID prevWalletId = this.walletId;
		UUID prevHoldTxId = this.holdTransactionId;
		boolean prevHeld = this.fundsHeld;

		this.walletId = walletId;
		this.holdTransactionId = holdTransactionId;
		this.fundsHeld = (holdTransactionId != null);
		try {
			return applyTransition(PaymentStatus.FUNDS_HELD);
		} catch (RuntimeException ex) {
			this.walletId = prevWalletId;
			this.holdTransactionId = prevHoldTxId;
			this.fundsHeld = prevHeld;
			throw ex;
		}
	}

	/**
	 * Transitions to SENT_TO_BILLER when request is dispatched; returns false if already SENT_TO_BILLER.
	 */
	public boolean markSentToBiller(String billerReference) {
		if (this.status == PaymentStatus.SENT_TO_BILLER) {
			return false;
		}
		boolean changed = applyTransition(PaymentStatus.SENT_TO_BILLER);
		if (changed && billerReference != null && !billerReference.isBlank()) {
			this.billerReference = billerReference.trim();
		}
		return changed;
	}

	/**
	 * Transitions to COMPLETED after wallet settlement confirmation; returns false if already COMPLETED.
	 */
	public boolean markCompleted(UUID settleTransactionId, String billerReference) {
		if (this.status == PaymentStatus.COMPLETED) {
			return false;
		}
		UUID prevSettleTxId = this.settleTransactionId;
		boolean prevHeld = this.fundsHeld;

		this.settleTransactionId = settleTransactionId;
		this.fundsHeld = false;
		try {
			boolean changed = applyTransition(PaymentStatus.COMPLETED);
			if (changed) {
				if (billerReference != null && !billerReference.isBlank()) {
					this.billerReference = billerReference.trim();
				}
				this.failureReason = null;
				this.nextRetryAt = null;
				this.retryLeaseUntil = null;
				this.reconciliationRequired = false;
			}
			return changed;
		} catch (RuntimeException ex) {
			this.settleTransactionId = prevSettleTxId;
			this.fundsHeld = prevHeld;
			throw ex;
		}
	}

	/**
	 * Transitions to FAILED on confirmed biller rejection; retains held funds until release is confirmed.
	 */
	public boolean markFailed(String failureReason) {
		if (this.status == PaymentStatus.FAILED) {
			return false;
		}
		boolean changed = applyTransition(PaymentStatus.FAILED);
		if (changed) {
			this.failureReason = trimToNull(failureReason);
			this.nextRetryAt = null;
			this.retryLeaseUntil = null;
			this.reconciliationRequired = false;
		}
		return changed;
	}

	/**
	 * Transitions to UNKNOWN on timeout/uncertain response, keeping held funds intact.
	 * Duplicate updates while already UNKNOWN update retry tracking without touching funds and return false.
	 */
	public boolean markUnknown(String reason, Instant nextRetryAt) {
		return markUnknown(reason, nextRetryAt, Instant.now());
	}

	/**
	 * Transitions to UNKNOWN on timeout/uncertain response using an explicit timestamp, keeping held funds intact.
	 */
	public boolean markUnknown(String reason, Instant nextRetryAt, Instant occurredAt) {
		Instant effectiveTime = occurredAt != null ? occurredAt : Instant.now();
		if (this.status == PaymentStatus.UNKNOWN) {
			this.retryCount += 1;
			this.lastRetryAt = effectiveTime;
			this.nextRetryAt = nextRetryAt;
			this.retryLeaseUntil = null;
			if (reason != null && !reason.isBlank()) {
				this.failureReason = reason.trim();
			}
			return false;
		}
		boolean changed = applyTransition(PaymentStatus.UNKNOWN);
		if (changed) {
			if (this.timedOutAt == null) {
				this.timedOutAt = effectiveTime;
			}
			this.failureReason = trimToNull(reason);
			this.nextRetryAt = nextRetryAt;
			this.retryLeaseUntil = null;
		}
		return changed;
	}

	/**
	 * Marks an UNKNOWN payment as exhausted/unsupported for automated retries and escalates it for reconciliation
	 * while keeping held funds intact.
	 */
	public void markEscalatedForReconciliation(String reason, Instant escalatedAt) {
		if (this.status != PaymentStatus.UNKNOWN) {
			throw new com.paylink.paylink.payment.exception.InvalidPaymentTransitionException(
					"Only UNKNOWN payments can be escalated for reconciliation; current status=" + this.status
			);
		}
		this.reconciliationRequired = true;
		this.escalatedAt = escalatedAt != null ? escalatedAt : Instant.now();
		this.nextRetryAt = null;
		this.retryLeaseUntil = null;
		if (reason != null && !reason.isBlank()) {
			this.failureReason = reason.trim();
		}
	}

	/**
	 * Transitions INITIATED -> REJECTED before processing; returns false if already REJECTED.
	 */
	public boolean markRejected(String reason) {
		if (this.status == PaymentStatus.REJECTED) {
			return false;
		}
		boolean changed = applyTransition(PaymentStatus.REJECTED);
		if (changed) {
			this.failureReason = trimToNull(reason);
		}
		return changed;
	}

	/**
	 * Transitions FAILED -> REFUNDED only after wallet held funds release is confirmed.
	 */
	public boolean markRefundedAfterHoldRelease(UUID releaseTransactionId) {
		if (this.status == PaymentStatus.REFUNDED) {
			return false;
		}
		UUID prevReleaseTxId = this.releaseTransactionId;
		UUID prevRefundTxId = this.refundTransactionId;
		boolean prevHeld = this.fundsHeld;

		this.releaseTransactionId = releaseTransactionId;
		this.refundTransactionId = releaseTransactionId;
		this.fundsHeld = (releaseTransactionId == null) && prevHeld;
		try {
			return applyTransition(PaymentStatus.REFUNDED);
		} catch (RuntimeException ex) {
			this.releaseTransactionId = prevReleaseTxId;
			this.refundTransactionId = prevRefundTxId;
			this.fundsHeld = prevHeld;
			throw ex;
		}
	}

	/**
	 * Transitions COMPLETED -> REFUNDED after a confirmed support refund of settled funds.
	 */
	public boolean markRefundedAfterSettlement(UUID refundTransactionId) {
		if (this.status == PaymentStatus.REFUNDED) {
			return false;
		}
		UUID prevRefundTxId = this.refundTransactionId;
		this.refundTransactionId = refundTransactionId;
		try {
			return applyTransition(PaymentStatus.REFUNDED);
		} catch (RuntimeException ex) {
			this.refundTransactionId = prevRefundTxId;
			throw ex;
		}
	}

	private boolean applyTransition(PaymentStatus targetStatus) {
		if (this.status == targetStatus) {
			return false;
		}
		PaymentStateRegistry.forStatus(this.status).validateTransition(this, targetStatus);
		this.status = targetStatus;
		return true;
	}

	private String trimToNull(String value) {
		return (value == null || value.isBlank()) ? null : value.trim();
	}

	public UUID getPaymentId() {
		return paymentId;
	}

	public void setPaymentId(UUID paymentId) {
		this.paymentId = paymentId;
	}

	public String getPaymentReference() {
		return paymentReference;
	}

	public void setPaymentReference(String paymentReference) {
		this.paymentReference = paymentReference;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public void setCustomerId(UUID customerId) {
		this.customerId = customerId;
	}

	public UUID getWalletId() {
		return walletId;
	}

	public void setWalletId(UUID walletId) {
		this.walletId = walletId;
	}

	public UUID getBillerId() {
		return billerId;
	}

	public void setBillerId(UUID billerId) {
		this.billerId = billerId;
	}

	public UUID getServiceId() {
		return serviceId;
	}

	public void setServiceId(UUID serviceId) {
		this.serviceId = serviceId;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public BigDecimal getFeeAmount() {
		return feeAmount;
	}

	public void setFeeAmount(BigDecimal feeAmount) {
		this.feeAmount = feeAmount;
	}

	public BigDecimal getTotalAmount() {
		return totalAmount;
	}

	public void setTotalAmount(BigDecimal totalAmount) {
		this.totalAmount = totalAmount;
	}

	public PaymentStatus getStatus() {
		return status;
	}

	public void setStatus(PaymentStatus status) {
		this.status = status;
	}

        public String getRequestHash() {
                return requestHash;
        }

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public void setIdempotencyKey(String idempotencyKey) {
		this.idempotencyKey = idempotencyKey;
	}

	public String getBillerReference() {
		return billerReference;
	}

	public void setBillerReference(String billerReference) {
		this.billerReference = billerReference;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public void setFailureReason(String failureReason) {
		this.failureReason = failureReason;
	}

	public Instant getTimedOutAt() {
		return timedOutAt;
	}

	public void setTimedOutAt(Instant timedOutAt) {
		this.timedOutAt = timedOutAt;
	}

	public boolean isFundsHeld() {
		return fundsHeld;
	}

	public void setFundsHeld(boolean fundsHeld) {
		this.fundsHeld = fundsHeld;
	}

	public UUID getHoldTransactionId() {
		return holdTransactionId;
	}

	public void setHoldTransactionId(UUID holdTransactionId) {
		this.holdTransactionId = holdTransactionId;
	}

	public UUID getSettleTransactionId() {
		return settleTransactionId;
	}

	public void setSettleTransactionId(UUID settleTransactionId) {
		this.settleTransactionId = settleTransactionId;
	}

	public UUID getReleaseTransactionId() {
		return releaseTransactionId;
	}

	public void setReleaseTransactionId(UUID releaseTransactionId) {
		this.releaseTransactionId = releaseTransactionId;
	}

	public UUID getRefundTransactionId() {
		return refundTransactionId;
	}

	public void setRefundTransactionId(UUID refundTransactionId) {
		this.refundTransactionId = refundTransactionId;
	}

	public int getRetryCount() {
		return retryCount;
	}

	public void setRetryCount(int retryCount) {
		this.retryCount = retryCount;
	}

	public Instant getLastRetryAt() {
		return lastRetryAt;
	}

	public void setLastRetryAt(Instant lastRetryAt) {
		this.lastRetryAt = lastRetryAt;
	}

	public Instant getNextRetryAt() {
		return nextRetryAt;
	}

	public void setNextRetryAt(Instant nextRetryAt) {
		this.nextRetryAt = nextRetryAt;
	}

	public Instant getRetryLeaseUntil() {
		return retryLeaseUntil;
	}

	public void setRetryLeaseUntil(Instant retryLeaseUntil) {
		this.retryLeaseUntil = retryLeaseUntil;
	}

	public boolean isReconciliationRequired() {
		return reconciliationRequired;
	}

	public void setReconciliationRequired(boolean reconciliationRequired) {
		this.reconciliationRequired = reconciliationRequired;
	}

	public Instant getEscalatedAt() {
		return escalatedAt;
	}

	public void setEscalatedAt(Instant escalatedAt) {
		this.escalatedAt = escalatedAt;
	}

	public long getVersion() {
		return version;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
