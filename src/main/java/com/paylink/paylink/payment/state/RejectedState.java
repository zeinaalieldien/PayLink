package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.PaymentStatus;

import java.util.Set;

/**
 * Terminal state for payments rejected prior to fund reservation/biller processing.
 */
final class RejectedState implements PaymentState {

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.REJECTED;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return Set.of();
	}
}
