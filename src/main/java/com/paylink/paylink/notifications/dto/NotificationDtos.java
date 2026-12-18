package com.paylink.paylink.notifications.dto;

import com.paylink.paylink.notifications.entity.NotificationAttemptOutcome;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Request and response DTOs for the PayLink Notifications module.
 */
public final class NotificationDtos {

	private NotificationDtos() {
	}

	public record SendPaymentNotificationRequest(
			@NotBlank(message = "Payment reference is required")
			@Size(max = 100)
			String paymentReference,
			@NotNull(message = "Customer ID is required")
			UUID customerId,
			@NotBlank(message = "Biller name is required")
			@Size(max = 120)
			String billerName,
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be positive")
			BigDecimal amount,
			@Size(max = 10)
			String currency,
			@NotNull(message = "Payment status is required")
			PaymentLifecycleStatus status,
			@Size(max = 300)
			String failureReason,
			Set<NotificationChannel> channels
	) {
	}

	public record NotificationResponse(
			UUID notificationId,
			String paymentReference,
			UUID customerId,
			NotificationChannel channel,
			NotificationType notificationType,
			String templateCode,
			String recipient,
			String subject,
			String messageBody,
			NotificationStatus status,
			int attemptCount,
			int retryCount,
			int maxRetries,
			int maxAttempts,
			String providerMessageId,
			String lastError,
			Instant nextRetryAt,
			Instant createdAt,
			Instant lastAttemptAt,
			Instant deliveredAt
	) {
	}

	public record NotificationAttemptResponse(
			UUID attemptId,
			UUID notificationId,
			int attemptNumber,
			boolean retry,
			NotificationAttemptOutcome outcome,
			String providerMessageId,
			String errorMessage,
			Instant attemptedAt,
			Instant nextRetryAt
	) {
	}

	public record NotificationDispatchSummary(
			String paymentReference,
			NotificationType notificationType,
			int createdCount,
			int skippedDuplicatesCount,
			List<NotificationResponse> notifications
	) {
	}

	public record RetryBatchResponse(
			int processedCount,
			int deliveredCount,
			int rescheduledCount,
			int undeliveredCount
	) {
	}
}
