package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.EnumSet;
import java.util.Set;

/**
 * State after confirmed biller settlement; cannot fail, and can become REFUNDED only via confirmed support refund.
 */
final class CompletedState implements PaymentState {

	private static final Set<PaymentStatus> ALLOWED = EnumSet.of(PaymentStatus.REFUNDED);

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.COMPLETED;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return ALLOWED;
	}

	@Override
	public void validateTransition(Payment payment, PaymentStatus targetStatus) {
		PaymentState.super.validateTransition(payment, targetStatus);
		if (payment.getRefundTransactionId() == null) {
			throw new InvalidPaymentTransitionException(
					"COMPLETED payment can become REFUNDED only after a confirmed wallet refund"
			);
		}
	}
}
