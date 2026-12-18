package com.paylink.paylink.notifications.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Immutable audit record of a single notification delivery attempt (initial or retry).
 */
@Entity
@Table(
		name = "notification_attempts",
		uniqueConstraints = {
				@UniqueConstraint(
						name = "uk_notification_attempts_num",
						columnNames = {"notification_id", "attempt_number"}
				)
		}
)
public class NotificationAttempt {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "attempt_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID attemptId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "notification_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID notificationId;

	@Column(name = "attempt_number", nullable = false, updatable = false)
	private int attemptNumber;

	@Column(name = "is_retry", nullable = false, updatable = false)
	private boolean retry;

	@Enumerated(EnumType.STRING)
	@Column(name = "outcome", nullable = false, updatable = false, length = 30)
	private NotificationAttemptOutcome outcome;

	@Column(name = "provider_message_id", updatable = false, length = 120)
	private String providerMessageId;

	@Column(name = "error_message", updatable = false, length = 500)
	private String errorMessage;

	@Column(name = "attempted_at", nullable = false, updatable = false)
	private Instant attemptedAt;

	@Column(name = "next_retry_at", updatable = false)
	private Instant nextRetryAt;

	@PrePersist
	void prePersist() {
		if (attemptedAt == null) {
			attemptedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
	}

	public UUID getAttemptId() {
		return attemptId;
	}

	public void setAttemptId(UUID attemptId) {
		this.attemptId = attemptId;
	}

	public UUID getNotificationId() {
		return notificationId;
	}

	public void setNotificationId(UUID notificationId) {
		this.notificationId = notificationId;
	}

	public int getAttemptNumber() {
		return attemptNumber;
	}

	public void setAttemptNumber(int attemptNumber) {
		this.attemptNumber = attemptNumber;
	}

	public boolean isRetry() {
		return retry;
	}

	public void setRetry(boolean retry) {
		this.retry = retry;
	}

	public NotificationAttemptOutcome getOutcome() {
		return outcome;
	}

	public void setOutcome(NotificationAttemptOutcome outcome) {
		this.outcome = outcome;
	}

	public String getProviderMessageId() {
		return providerMessageId;
	}

	public void setProviderMessageId(String providerMessageId) {
		this.providerMessageId = providerMessageId;
	}

	public String getErrorMessage() {
		return errorMessage;
	}

	public void setErrorMessage(String errorMessage) {
		this.errorMessage = errorMessage;
	}

	public Instant getAttemptedAt() {
		return attemptedAt;
	}

	public void setAttemptedAt(Instant attemptedAt) {
		this.attemptedAt = attemptedAt;
	}

	public Instant getNextRetryAt() {
		return nextRetryAt;
	}

	public void setNextRetryAt(Instant nextRetryAt) {
		this.nextRetryAt = nextRetryAt;
	}
}
