package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.PaymentStatus;

import java.util.Set;

/**
 * Terminal state for payments whose held or settled funds have been returned to the customer's available balance.
 */
final class RefundedState implements PaymentState {

	@Override
	public PaymentStatus getStatus() {
		return PaymentStatus.REFUNDED;
	}

	@Override
	public Set<PaymentStatus> getAllowedNextStatuses() {
		return Set.of();
	}
}
