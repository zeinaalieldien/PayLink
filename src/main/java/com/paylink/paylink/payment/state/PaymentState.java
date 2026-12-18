package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;

import java.util.Set;

/**
 * State pattern contract defining permitted lifecycle transitions and invariants for each {@link PaymentStatus}.
 */
public interface PaymentState {

	PaymentStatus getStatus();

	Set<PaymentStatus> getAllowedNextStatuses();

	default boolean canTransitionTo(PaymentStatus targetStatus) {
		return getAllowedNextStatuses().contains(targetStatus);
	}

	default void validateTransition(Payment payment, PaymentStatus targetStatus) {
		if (!canTransitionTo(targetStatus)) {
			throw new InvalidPaymentTransitionException(
					"Invalid payment status transition from " + getStatus() + " to " + targetStatus
			);
		}
	}
}
