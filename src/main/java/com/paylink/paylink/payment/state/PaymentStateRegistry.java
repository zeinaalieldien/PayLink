package com.paylink.paylink.payment.state;

import com.paylink.paylink.payment.entity.PaymentStatus;

import java.util.EnumMap;
import java.util.Map;

/**
 * Lookup registry mapping each {@link PaymentStatus} to its stateless {@link PaymentState} behavior.
 */
public final class PaymentStateRegistry {

	private static final Map<PaymentStatus, PaymentState> STATES = new EnumMap<>(PaymentStatus.class);

	static {
		register(new InitiatedState());
		register(new FundsHeldState());
		register(new SentToBillerState());
		register(new UnknownState());
		register(new FailedState());
		register(new CompletedState());
		register(new RejectedState());
		register(new RefundedState());
	}

	private PaymentStateRegistry() {
	}

	private static void register(PaymentState state) {
		STATES.put(state.getStatus(), state);
	}

	public static PaymentState forStatus(PaymentStatus status) {
		PaymentState state = STATES.get(status);
		if (state == null) {
			throw new IllegalStateException("No PaymentState registered for status: " + status);
		}
		return state;
	}
}
