package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.EnumSet;
import java.util.Set;

/**
 * Initial state when a payment is created before funds are reserved or validation fails.
 */
final class InitiatedState implements PaymentState {

	private static final Set<PaymentStatus> ALLOWED = EnumSet.of(
			PaymentStatus.FUNDS_HELD,
			PaymentStatus.REJECTED
	);

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.INITIATED;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return ALLOWED;
	}

	@Override
	public void validateTransition(Payment payment, PaymentStatus targetStatus) {
		PaymentState.super.validateTransition(payment, targetStatus);
		if (targetStatus == PaymentStatus.FUNDS_HELD
				&& (!payment.isFundsHeld() || payment.getHoldTransactionId() == null)) {
			throw new InvalidPaymentTransitionException(
					"Cannot transition to FUNDS_HELD without a confirmed wallet hold"
			);
		}
		if (targetStatus == PaymentStatus.REJECTED && payment.isFundsHeld()) {
			throw new InvalidPaymentTransitionException(
					"Cannot mark payment REJECTED while wallet funds are held"
			);
		}
	}
}
