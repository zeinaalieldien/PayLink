package com.paylink.paylink.payment.retry;

import java.util.Objects;
import java.util.UUID;

/**
 * Concrete {@link PaymentRetryCommand} that verifies and resolves one {@code UNKNOWN} payment.
 */
public class VerifyUnknownPaymentCommand implements PaymentRetryCommand {

	private final UUID paymentId;
	private final UnknownPaymentRetryService retryService;

	public VerifyUnknownPaymentCommand(UUID paymentId, UnknownPaymentRetryService retryService) {
		this.paymentId = Objects.requireNonNull(paymentId, "paymentId is required");
		this.retryService = Objects.requireNonNull(retryService, "retryService is required");
	}

	@Override
	public UUID getPaymentId() {
		return paymentId;
	}

	@Override
	public RetryExecutionOutcome execute() {
		return retryService.executeRetry(paymentId);
	}
}
