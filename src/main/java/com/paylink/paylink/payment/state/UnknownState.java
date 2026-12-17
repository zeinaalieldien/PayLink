package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.EnumSet;
import java.util.Set;

/**
 * State after a biller timeout or uncertain response; retains held funds until outcome is resolved.
 */
final class UnknownState implements PaymentState {

	private static final Set<PaymentStatus> ALLOWED = EnumSet.of(
			PaymentStatus.COMPLETED,
			PaymentStatus.FAILED
	);

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.UNKNOWN;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return ALLOWED;
	}

	@Override
	public void validateTransition(Payment payment, PaymentStatus targetStatus) {
		PaymentState.super.validateTransition(payment, targetStatus);
		if (targetStatus == PaymentStatus.COMPLETED
				&& (payment.isFundsHeld() || payment.getSettleTransactionId() == null)) {
			throw new InvalidPaymentTransitionException(
					"Cannot mark UNKNOWN payment COMPLETED until held funds are settled"
			);
		}
		if (targetStatus == PaymentStatus.FAILED && !payment.isFundsHeld()) {
			throw new InvalidPaymentTransitionException(
					"UNKNOWN payment must still hold funds when confirmed FAILED before release"
			);
		}
	}
}
