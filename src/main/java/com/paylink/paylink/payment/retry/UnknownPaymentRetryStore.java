package com.paylink.paylink.payment.retry;

import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages short transactional claim/lease updates for {@code UNKNOWN} payments so database row locks
 * are never held across external biller HTTP calls.
 */
@Component
public class UnknownPaymentRetryStore {

	private final PaymentRepository paymentRepository;
	private final BillerRepository billerRepository;

	public UnknownPaymentRetryStore(PaymentRepository paymentRepository, BillerRepository billerRepository) {
		this.paymentRepository = paymentRepository;
		this.billerRepository = billerRepository;
	}

	@Transactional
	public ClaimResult claimForRetry(UUID paymentId, Instant now, int maxAttempts, long leaseSeconds) {
		Optional<Payment> maybePayment = paymentRepository.findByIdForUpdate(paymentId);
		if (maybePayment.isEmpty()) {
			return ClaimResult.skip(RetryExecutionOutcome.SKIPPED_NOT_UNKNOWN);
		}
		Payment payment = maybePayment.get();
		if (payment.getStatus() != PaymentStatus.UNKNOWN) {
			return ClaimResult.skip(RetryExecutionOutcome.SKIPPED_NOT_UNKNOWN);
		}
		if (payment.isReconciliationRequired()) {
			return ClaimResult.skip(RetryExecutionOutcome.SKIPPED_ESCALATED);
		}
		if (payment.getRetryLeaseUntil() != null && payment.getRetryLeaseUntil().isAfter(now)) {
			return ClaimResult.skip(RetryExecutionOutcome.SKIPPED_CONCURRENT);
		}
		if (payment.getRetryCount() >= maxAttempts) {
			return ClaimResult.exhausted(payment);
		}

		payment.setRetryLeaseUntil(now.plusSeconds(leaseSeconds));
		Payment saved = paymentRepository.saveAndFlush(payment);

		String billerCode = billerRepository.findById(saved.getBillerId())
				.map(Biller::getCode)
				.orElse(null);

		return ClaimResult.claimed(saved, billerCode);
	}

	@Transactional
	public void releaseLease(UUID paymentId) {
		paymentRepository.findByIdForUpdate(paymentId).ifPresent(payment -> {
			if (payment.getRetryLeaseUntil() != null) {
				payment.setRetryLeaseUntil(null);
				paymentRepository.saveAndFlush(payment);
			}
		});
	}

	public record ClaimResult(
			boolean claimed,
			boolean exhausted,
			RetryExecutionOutcome skipOutcome,
			Payment payment,
			String billerCode
	) {
		static ClaimResult claimed(Payment payment, String billerCode) {
			return new ClaimResult(true, false, null, payment, billerCode);
		}

		static ClaimResult exhausted(Payment payment) {
			return new ClaimResult(false, true, RetryExecutionOutcome.ESCALATED_MAX_RETRIES, payment, null);
		}

		static ClaimResult skip(RetryExecutionOutcome outcome) {
			return new ClaimResult(false, false, outcome, null, null);
		}
	}
}
