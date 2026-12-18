package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.EnumSet;
import java.util.Set;

/**
 * State after the payment request has been dispatched to the external biller adapter.
 */
final class SentToBillerState implements PaymentState {

	private static final Set<PaymentStatus> ALLOWED = EnumSet.of(
			PaymentStatus.COMPLETED,
			PaymentStatus.FAILED,
			PaymentStatus.UNKNOWN
	);

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.SENT_TO_BILLER;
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
					"Cannot mark payment COMPLETED until held funds are settled"
			);
		}
		if ((targetStatus == PaymentStatus.UNKNOWN || targetStatus == PaymentStatus.FAILED)
				&& !payment.isFundsHeld()) {
			throw new InvalidPaymentTransitionException(
					"Payment transitioning to " + targetStatus + " must retain its held funds"
			);
		}
	}
}
