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
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Persisted customer notification record mapped to NOTIFICATIONS (FR-26).
 */
@Entity
@Table(
		name = "notifications",
		uniqueConstraints = {
				@UniqueConstraint(
						name = "uk_notifications_ref_type_channel",
						columnNames = {"payment_reference", "notification_type", "channel"}
				)
		}
)
public class Notification {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "notification_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID notificationId;

	@Column(name = "payment_reference", nullable = false, length = 100)
	private String paymentReference;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "customer_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID customerId;

	@Enumerated(EnumType.STRING)
	@Column(name = "channel", nullable = false, length = 20)
	private NotificationChannel channel;

	@Enumerated(EnumType.STRING)
	@Column(name = "notification_type", nullable = false, length = 30)
	private NotificationType notificationType;

	@Column(name = "template_code", nullable = false, length = 60)
	private String templateCode;

	@Column(name = "recipient", nullable = false, length = 200)
	private String recipient;

	@Column(name = "subject", length = 200)
	private String subject;

	@Column(name = "message_body", nullable = false, columnDefinition = "TEXT")
	private String messageBody;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private NotificationStatus status;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount = 0;

	@Column(name = "retry_count", nullable = false)
	private int retryCount = 0;

	@Column(name = "max_retries", nullable = false)
	private int maxRetries = 3;

	@Column(name = "max_attempts", nullable = false)
	private int maxAttempts = 4;

	@Column(name = "provider_message_id", length = 120)
	private String providerMessageId;

	@Column(name = "last_error", length = 500)
	private String lastError;

	@Column(name = "next_retry_at")
	private Instant nextRetryAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "last_attempt_at")
	private Instant lastAttemptAt;

	@Column(name = "delivered_at")
	private Instant deliveredAt;

	@Version
	@Column(name = "version", nullable = false)
	private long version = 0L;

	@PrePersist
	void prePersist() {
		if (createdAt == null) {
			createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
	}

	public UUID getNotificationId() {
		return notificationId;
	}

	public void setNotificationId(UUID notificationId) {
		this.notificationId = notificationId;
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

	public NotificationChannel getChannel() {
		return channel;
	}

	public void setChannel(NotificationChannel channel) {
		this.channel = channel;
	}

	public NotificationType getNotificationType() {
		return notificationType;
	}

	public void setNotificationType(NotificationType notificationType) {
		this.notificationType = notificationType;
	}

	public String getTemplateCode() {
		return templateCode;
	}

	public void setTemplateCode(String templateCode) {
		this.templateCode = templateCode;
	}

	public String getRecipient() {
		return recipient;
	}

	public void setRecipient(String recipient) {
		this.recipient = recipient;
	}

	public String getSubject() {
		return subject;
	}

	public void setSubject(String subject) {
		this.subject = subject;
	}

	public String getMessageBody() {
		return messageBody;
	}

	public void setMessageBody(String messageBody) {
		this.messageBody = messageBody;
	}

	public NotificationStatus getStatus() {
		return status;
	}

	public void setStatus(NotificationStatus status) {
		this.status = status;
	}

	public int getAttemptCount() {
		return attemptCount;
	}

	public void setAttemptCount(int attemptCount) {
		this.attemptCount = attemptCount;
	}

	public int getRetryCount() {
		return retryCount;
	}

	public void setRetryCount(int retryCount) {
		this.retryCount = retryCount;
	}

	public int getMaxRetries() {
		return maxRetries;
	}

	public void setMaxRetries(int maxRetries) {
		this.maxRetries = maxRetries;
	}

	public int getMaxAttempts() {
		return maxAttempts;
	}

	public void setMaxAttempts(int maxAttempts) {
		this.maxAttempts = maxAttempts;
	}

	public String getProviderMessageId() {
		return providerMessageId;
	}

	public void setProviderMessageId(String providerMessageId) {
		this.providerMessageId = providerMessageId;
	}

	public String getLastError() {
		return lastError;
	}

	public void setLastError(String lastError) {
		this.lastError = lastError;
	}

	public Instant getNextRetryAt() {
		return nextRetryAt;
	}

	public void setNextRetryAt(Instant nextRetryAt) {
		this.nextRetryAt = nextRetryAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}

	public Instant getLastAttemptAt() {
		return lastAttemptAt;
	}

	public void setLastAttemptAt(Instant lastAttemptAt) {
		this.lastAttemptAt = lastAttemptAt;
	}

	public Instant getDeliveredAt() {
		return deliveredAt;
	}

	public void setDeliveredAt(Instant deliveredAt) {
		this.deliveredAt = deliveredAt;
	}

	public long getVersion() {
		return version;
	}
}
