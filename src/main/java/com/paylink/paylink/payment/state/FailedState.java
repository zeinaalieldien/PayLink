package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.EnumSet;
import java.util.Set;

/**
 * State after a confirmed unsuccessful biller response; can become REFUNDED only after hold release is confirmed.
 */
final class FailedState implements PaymentState {

	private static final Set<PaymentStatus> ALLOWED = EnumSet.of(PaymentStatus.REFUNDED);

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.FAILED;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return ALLOWED;
	}

	@Override
	public void validateTransition(Payment payment, PaymentStatus targetStatus) {
		PaymentState.super.validateTransition(payment, targetStatus);
		if (payment.isFundsHeld() || payment.getReleaseTransactionId() == null) {
			throw new InvalidPaymentTransitionException(
					"FAILED payment can become REFUNDED only after wallet held funds release is confirmed"
			);
		}
	}
}
