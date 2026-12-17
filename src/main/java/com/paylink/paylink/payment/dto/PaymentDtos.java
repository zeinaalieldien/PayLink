package com.paylink.paylink.payment.dto;

import com.paylink.paylink.payment.entity.PaymentStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Request and response DTOs for Payment Processing APIs.
 */
public final class PaymentDtos {

	private PaymentDtos() {
	}

	public record CreatePaymentRequest(
			@NotNull(message = "Biller ID is required")
			UUID billerId,
			@NotNull(message = "Service ID is required")
			UUID serviceId,
			@NotNull(message = "Payment amount is required")
			@DecimalMin(value = "0.01", message = "Payment amount must be greater than 0.00")
			BigDecimal amount,
			@Size(max = 50, message = "Promotion code must not exceed 50 characters")
			String promoCode,
			Map<String, String> inputs
	) {
	}

	public record PaymentResponse(
			UUID paymentId,
			String paymentReference,
			UUID customerId,
			UUID walletId,
			UUID billerId,
			UUID serviceId,
			BigDecimal amount,
			BigDecimal feeAmount,
			BigDecimal totalAmount,
			PaymentStatus status,
			String billerReference,
			String failureReason,
			boolean fundsHeld,
			int retryCount,
			Instant createdAt,
			Instant updatedAt,
			String statusMessage,
			Instant timedOutAt,
			Instant nextRetryAt,
			boolean reconciliationRequired
	) {
		public PaymentResponse(
				UUID paymentId,
				String paymentReference,
				UUID customerId,
				UUID walletId,
				UUID billerId,
				UUID serviceId,
				BigDecimal amount,
				BigDecimal feeAmount,
				BigDecimal totalAmount,
				PaymentStatus status,
				String billerReference,
				String failureReason,
				boolean fundsHeld,
				int retryCount,
				Instant createdAt,
				Instant updatedAt
		) {
			this(
					paymentId,
					paymentReference,
					customerId,
					walletId,
					billerId,
					serviceId,
					amount,
					feeAmount,
					totalAmount,
					status,
					billerReference,
					failureReason,
					fundsHeld,
					retryCount,
					createdAt,
					updatedAt,
					null,
					null,
					null,
					false
			);
		}
	}

	public record PaymentStatusHistoryResponse(
			UUID historyId,
			UUID paymentId,
			PaymentStatus oldStatus,
			PaymentStatus newStatus,
			String reason,
			UUID actorUserId,
			String correlationId,
			Instant changedAt
	) {
	}
}
