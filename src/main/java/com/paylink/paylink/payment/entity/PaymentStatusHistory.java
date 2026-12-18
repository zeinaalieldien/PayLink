package com.paylink.paylink.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only audit history of every payment lifecycle state transition (NFR-5).
 */
@Entity
@Immutable
@Table(name = "payment_status_history")
public class PaymentStatusHistory {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "history_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID historyId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "payment_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID paymentId;

	@Enumerated(EnumType.STRING)
	@Column(name = "old_status", updatable = false, length = 30)
	private PaymentStatus oldStatus;

	@Enumerated(EnumType.STRING)
	@Column(name = "new_status", nullable = false, updatable = false, length = 30)
	private PaymentStatus newStatus;

	@Column(name = "reason", updatable = false, length = 500)
	private String reason;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "actor_user_id", updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID actorUserId;

	@Column(name = "correlation_id", updatable = false, length = 64)
	private String correlationId;

	@Column(name = "changed_at", nullable = false, updatable = false)
	private Instant changedAt;

	@PrePersist
	void prePersist() {
		if (changedAt == null) {
			changedAt = Instant.now();
		}
	}

	public UUID getHistoryId() {
		return historyId;
	}

	public void setHistoryId(UUID historyId) {
		this.historyId = historyId;
	}

	public UUID getPaymentId() {
		return paymentId;
	}

	public void setPaymentId(UUID paymentId) {
		this.paymentId = paymentId;
	}

	public PaymentStatus getOldStatus() {
		return oldStatus;
	}

	public void setOldStatus(PaymentStatus oldStatus) {
		this.oldStatus = oldStatus;
	}

	public PaymentStatus getNewStatus() {
		return newStatus;
	}

	public void setNewStatus(PaymentStatus newStatus) {
		this.newStatus = newStatus;
	}

	public String getReason() {
		return reason;
	}

	public void setReason(String reason) {
		this.reason = reason;
	}

	public UUID getActorUserId() {
		return actorUserId;
	}

	public void setActorUserId(UUID actorUserId) {
		this.actorUserId = actorUserId;
	}

	public String getCorrelationId() {
		return correlationId;
	}

	public void setCorrelationId(String correlationId) {
		this.correlationId = correlationId;
	}

	public Instant getChangedAt() {
		return changedAt;
	}

	public void setChangedAt(Instant changedAt) {
		this.changedAt = changedAt;
	}
}
