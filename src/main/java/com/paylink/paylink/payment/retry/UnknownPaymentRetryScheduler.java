package com.paylink.paylink.payment.retry;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled trigger that runs bounded status-inquiry retries for due {@code UNKNOWN} payments.
 */
@Component
@ConditionalOnProperty(prefix = "paylink.payment.retry", name = "scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class UnknownPaymentRetryScheduler {

	private final UnknownPaymentRetryService retryService;

	public UnknownPaymentRetryScheduler(UnknownPaymentRetryService retryService) {
		this.retryService = retryService;
	}

	@Scheduled(fixedDelayString = "${paylink.payment.retry.scheduler-interval-ms:30000}")
	public void pollDueUnknownPayments() {
		retryService.processDueRetries();
	}
}
