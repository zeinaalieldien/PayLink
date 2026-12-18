package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.EnumSet;
import java.util.Set;

/**
 * State after the customer's wallet has reserved the total payment amount in held_balance.
 */
final class FundsHeldState implements PaymentState {

	private static final Set<PaymentStatus> ALLOWED = EnumSet.of(PaymentStatus.SENT_TO_BILLER);

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.FUNDS_HELD;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return ALLOWED;
	}

	@Override
	public void validateTransition(Payment payment, PaymentStatus targetStatus) {
		PaymentState.super.validateTransition(payment, targetStatus);
		if (!payment.isFundsHeld()) {
			throw new InvalidPaymentTransitionException(
					"Cannot dispatch to biller unless held funds are reserved"
			);
		}
	}
}
