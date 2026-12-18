package com.paylink.paylink.payment;

import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;
import com.paylink.paylink.payment.state.PaymentState;
import com.paylink.paylink.payment.state.PaymentStateRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

	private static final Map<PaymentStatus, Set<PaymentStatus>> EXPECTED_ALLOWED = Map.of(
			PaymentStatus.INITIATED, Set.of(PaymentStatus.FUNDS_HELD, PaymentStatus.REJECTED),
			PaymentStatus.FUNDS_HELD, Set.of(PaymentStatus.SENT_TO_BILLER),
			PaymentStatus.SENT_TO_BILLER, Set.of(PaymentStatus.COMPLETED, PaymentStatus.FAILED, PaymentStatus.UNKNOWN),
			PaymentStatus.UNKNOWN, Set.of(PaymentStatus.COMPLETED, PaymentStatus.FAILED),
			PaymentStatus.FAILED, Set.of(PaymentStatus.REFUNDED),
			PaymentStatus.COMPLETED, Set.of(PaymentStatus.REFUNDED),
			PaymentStatus.REJECTED, Set.of(),
			PaymentStatus.REFUNDED, Set.of()
	);

	static Stream<Arguments> allStatusPairs() {
		return Stream.of(PaymentStatus.values())
				.flatMap(from -> Stream.of(PaymentStatus.values())
						.map(to -> Arguments.of(from, to)));
	}

	@ParameterizedTest
	@MethodSource("allStatusPairs")
	void verifiesEveryAllowedAndForbiddenTransition(PaymentStatus from, PaymentStatus to) {
		PaymentState state = PaymentStateRegistry.forStatus(from);
		boolean expectedAllowed = EXPECTED_ALLOWED.get(from).contains(to);

		assertThat(state.canTransitionTo(to)).isEqualTo(expectedAllowed);

		if (from != to && !expectedAllowed) {
			Payment payment = paymentInStatus(from);
			assertThatThrownBy(() -> state.validateTransition(payment, to))
					.isInstanceOf(InvalidPaymentTransitionException.class)
					.hasMessageContaining(from.name())
					.hasMessageContaining(to.name());
		}
	}

	@Test
	void newlyCreatedPaymentStartsAsInitiatedWithBigDecimalTotals() {
		Payment payment = Payment.create(
				UUID.randomUUID(),
				UUID.randomUUID(),
				UUID.randomUUID(),
				new BigDecimal("150.00"),
				new BigDecimal("2.50"),
				"idem-new-1",
				"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);

		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.INITIATED);
		assertThat(payment.getAmount()).isEqualByComparingTo("150.00");
		assertThat(payment.getFeeAmount()).isEqualByComparingTo("2.50");
		assertThat(payment.getTotalAmount()).isEqualByComparingTo("152.50");
		assertThat(payment.getPaymentReference()).startsWith("PAY-");
		assertThat(payment.isFundsHeld()).isFalse();
	}

	@Test
	void completedPaymentCannotBeFailedAndRejectedPaymentCannotBeCompleted() {
		Payment completed = paymentInStatus(PaymentStatus.COMPLETED);
		assertThatThrownBy(() -> completed.markFailed("Late error"))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		assertThat(completed.getStatus()).isEqualTo(PaymentStatus.COMPLETED);

		Payment rejected = paymentInStatus(PaymentStatus.REJECTED);
		assertThatThrownBy(() -> rejected.markCompleted(UUID.randomUUID(), "BILLER-REF-1"))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		assertThat(rejected.getStatus()).isEqualTo(PaymentStatus.REJECTED);
	}

	@Test
	void unknownPaymentRetainsHoldAndCannotBeRefundedDirectly() {
		Payment payment = paymentInStatus(PaymentStatus.SENT_TO_BILLER);
		assertThat(payment.isFundsHeld()).isTrue();

		Instant retryAt = Instant.now().plusSeconds(60);
		boolean movedToUnknown = payment.markUnknown("Biller timeout after 10s", retryAt);

		assertThat(movedToUnknown).isTrue();
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
		assertThat(payment.isFundsHeld()).isTrue();
		assertThat(payment.getReleaseTransactionId()).isNull();

		// UNKNOWN cannot jump to REFUNDED without first being confirmed FAILED and released
		assertThatThrownBy(() -> payment.markRefundedAfterHoldRelease(UUID.randomUUID()))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
		assertThat(payment.isFundsHeld()).isTrue();
	}

	@Test
	void failedPaymentCannotBecomeRefundedWithoutConfirmedWalletRelease() {
		Payment failed = paymentInStatus(PaymentStatus.FAILED);
		assertThat(failed.isFundsHeld()).isTrue();

		assertThatThrownBy(() -> failed.markRefundedAfterHoldRelease(null))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("release");
		assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
		assertThat(failed.isFundsHeld()).isTrue();

		boolean refunded = failed.markRefundedAfterHoldRelease(UUID.randomUUID());
		assertThat(refunded).isTrue();
		assertThat(failed.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(failed.isFundsHeld()).isFalse();
	}

	private Payment paymentInStatus(PaymentStatus target) {
		Payment payment = Payment.create(
				UUID.randomUUID(),
				UUID.randomUUID(),
				UUID.randomUUID(),
				new BigDecimal("100.00"),
				new BigDecimal("2.50"),
				"idem-" + UUID.randomUUID(),
				"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		UUID walletId = UUID.randomUUID();
		switch (target) {
			case INITIATED -> {
				return payment;
			}
			case REJECTED -> {
				payment.markRejected("Validation rejected");
				return payment;
			}
			case FUNDS_HELD -> {
				payment.markFundsHeld(walletId, UUID.randomUUID());
				return payment;
			}
			case SENT_TO_BILLER -> {
				payment.markFundsHeld(walletId, UUID.randomUUID());
				payment.markSentToBiller("EXT-1");
				return payment;
			}
			case UNKNOWN -> {
				payment.markFundsHeld(walletId, UUID.randomUUID());
				payment.markSentToBiller("EXT-1");
				payment.markUnknown("Timeout", Instant.now().plusSeconds(60));
				return payment;
			}
			case FAILED -> {
				payment.markFundsHeld(walletId, UUID.randomUUID());
				payment.markSentToBiller("EXT-1");
				payment.markFailed("Invalid meter");
				return payment;
			}
			case COMPLETED -> {
				payment.markFundsHeld(walletId, UUID.randomUUID());
				payment.markSentToBiller("EXT-1");
				payment.markCompleted(UUID.randomUUID(), "EXT-1");
				return payment;
			}
			case REFUNDED -> {
				payment.markFundsHeld(walletId, UUID.randomUUID());
				payment.markSentToBiller("EXT-1");
				payment.markFailed("Invalid meter");
				payment.markRefundedAfterHoldRelease(UUID.randomUUID());
				return payment;
			}
		}
		throw new IllegalStateException("Unhandled status " + target);
	}
}
