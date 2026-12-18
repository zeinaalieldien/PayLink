package com.paylink.paylink.payment.retry;

import java.util.UUID;

/**
 * Command pattern contract for executing a single bounded retry / status verification
 * on an {@code UNKNOWN} payment.
 */
public interface PaymentRetryCommand {

	UUID getPaymentId();

	RetryExecutionOutcome execute();
}
