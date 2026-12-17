package com.paylink.paylink.payment;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentAttempt;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.entity.PaymentStatusHistory;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;
import com.paylink.paylink.payment.state.PaymentState;
import com.paylink.paylink.payment.state.PaymentStateRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentDomainTest {

	private static final String VALID_HASH = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

	@Test
	void paymentCreateValidatesInputsAndNormalizesAmounts() {
		UUID customerId = UUID.randomUUID();
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();

		assertThatThrownBy(() -> Payment.create(null, billerId, serviceId, BigDecimal.TEN, BigDecimal.ZERO, "k", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, null, serviceId, BigDecimal.TEN, BigDecimal.ZERO, "k", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, billerId, null, BigDecimal.TEN, BigDecimal.ZERO, "k", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, billerId, serviceId, BigDecimal.TEN, BigDecimal.ZERO, "  ", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, billerId, serviceId, BigDecimal.TEN, BigDecimal.ZERO, "k", "not-a-hash"))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, billerId, serviceId, BigDecimal.ZERO, BigDecimal.ZERO, "k", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, billerId, serviceId, new BigDecimal("-1.00"), BigDecimal.ZERO, "k", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> Payment.create(customerId, billerId, serviceId, BigDecimal.TEN, new BigDecimal("-0.01"), "k", VALID_HASH))
				.isInstanceOf(InvalidOperationException.class);

		Payment p = Payment.create(customerId, billerId, serviceId, new BigDecimal("99.995"), null, " key-1 ", VALID_HASH.toUpperCase());
		assertThat(p.getAmount()).isEqualByComparingTo("100.00");
		assertThat(p.getFeeAmount()).isEqualByComparingTo("0.00");
		assertThat(p.getTotalAmount()).isEqualByComparingTo("100.00");
		assertThat(p.getIdempotencyKey()).isEqualTo("key-1");
		assertThat(p.getRequestHash()).isEqualTo(VALID_HASH);
		assertThat(p.canTransitionTo(PaymentStatus.FUNDS_HELD)).isTrue();
		assertThat(p.canTransitionTo(PaymentStatus.COMPLETED)).isFalse();
	}

	@Test
	void stateInvariantsRejectMissingFinancialConfirmations() {
		// INITIATED -> FUNDS_HELD requires holdTransactionId and fundsHeld=true
		Payment initiated = newPayment();
		PaymentState initiatedState = PaymentStateRegistry.forStatus(PaymentStatus.INITIATED);
		assertThatThrownBy(() -> initiatedState.validateTransition(initiated, PaymentStatus.FUNDS_HELD))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("hold");

		initiated.setFundsHeld(true);
		assertThatThrownBy(() -> initiatedState.validateTransition(initiated, PaymentStatus.REJECTED))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("REJECTED");

		// FUNDS_HELD -> SENT_TO_BILLER requires fundsHeld=true
		Payment fundsHeld = newPayment();
		fundsHeld.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		fundsHeld.setFundsHeld(false);
		assertThatThrownBy(() -> PaymentStateRegistry.forStatus(PaymentStatus.FUNDS_HELD)
				.validateTransition(fundsHeld, PaymentStatus.SENT_TO_BILLER))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("held funds");

		// SENT_TO_BILLER invariants
		Payment sent = newPayment();
		sent.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		sent.markSentToBiller("REF-1");
		PaymentState sentState = PaymentStateRegistry.forStatus(PaymentStatus.SENT_TO_BILLER);
		assertThatThrownBy(() -> sentState.validateTransition(sent, PaymentStatus.COMPLETED))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("settled");

		sent.setFundsHeld(false);
		assertThatThrownBy(() -> sentState.validateTransition(sent, PaymentStatus.UNKNOWN))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("retain its held funds");
		assertThatThrownBy(() -> sentState.validateTransition(sent, PaymentStatus.FAILED))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("retain its held funds");

		// UNKNOWN invariants
		Payment unknown = newPayment();
		unknown.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		unknown.markSentToBiller("REF-2");
		unknown.markUnknown("Timeout", Instant.now().plusSeconds(60));
		PaymentState unknownState = PaymentStateRegistry.forStatus(PaymentStatus.UNKNOWN);
		assertThatThrownBy(() -> unknownState.validateTransition(unknown, PaymentStatus.COMPLETED))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("settled");
		unknown.setFundsHeld(false);
		assertThatThrownBy(() -> unknownState.validateTransition(unknown, PaymentStatus.FAILED))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("hold funds");

		// COMPLETED -> REFUNDED requires refundTransactionId
		Payment completed = newPayment();
		completed.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		completed.markSentToBiller("REF-3");
		completed.markCompleted(UUID.randomUUID(), "REF-3");
		assertThatThrownBy(() -> PaymentStateRegistry.forStatus(PaymentStatus.COMPLETED)
				.validateTransition(completed, PaymentStatus.REFUNDED))
				.isInstanceOf(InvalidPaymentTransitionException.class)
				.hasMessageContaining("refund");

		assertThatThrownBy(() -> PaymentStateRegistry.forStatus(null))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void entityRollbackAndDuplicateTransitionGuardsPreserveConsistentState() {
		UUID walletId = UUID.randomUUID();
		Payment p = newPayment();

		// Invalid markFundsHeld without txId rolls back fields
		assertThatThrownBy(() -> p.markFundsHeld(walletId, null))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		assertThat(p.getWalletId()).isNull();
		assertThat(p.getHoldTransactionId()).isNull();
		assertThat(p.isFundsHeld()).isFalse();

		// Valid hold then duplicate hold returns false
		UUID holdTx = UUID.randomUUID();
		assertThat(p.markFundsHeld(walletId, holdTx)).isTrue();
		assertThat(p.markFundsHeld(walletId, holdTx)).isFalse();

		// Invalid markCompleted from FUNDS_HELD rolls back settleTransactionId & fundsHeld
		assertThatThrownBy(() -> p.markCompleted(UUID.randomUUID(), "EXT"))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		assertThat(p.getSettleTransactionId()).isNull();
		assertThat(p.isFundsHeld()).isTrue();

		// Escalate only allowed when UNKNOWN
		assertThatThrownBy(() -> p.markEscalatedForReconciliation("Not unknown", Instant.now()))
				.isInstanceOf(InvalidPaymentTransitionException.class);

		p.markSentToBiller("EXT-1");
		assertThat(p.markSentToBiller("EXT-2")).isFalse();

		// Complete then refund settlement + duplicate check
		UUID settleTx = UUID.randomUUID();
		assertThat(p.markCompleted(settleTx, "EXT-FINAL")).isTrue();
		assertThat(p.markCompleted(settleTx, "EXT-FINAL")).isFalse();

		assertThatThrownBy(() -> p.markRefundedAfterSettlement(null))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		assertThat(p.getRefundTransactionId()).isNull();

		UUID refundTx = UUID.randomUUID();
		assertThat(p.markRefundedAfterSettlement(refundTx)).isTrue();
		assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(p.markRefundedAfterSettlement(refundTx)).isFalse();
	}

	@Test
	void paymentAttemptAndHistoryEntitiesStoreAuditFields() {
		UUID customerId = UUID.randomUUID();
		Instant now = Instant.parse("2026-12-17T15:00:00Z");
		PaymentAttempt attempt = new PaymentAttempt(customerId, "idem-att-1", now);
		assertThat(attempt.getCustomerId()).isEqualTo(customerId);
		assertThat(attempt.getIdempotencyKey()).isEqualTo("idem-att-1");
		assertThat(attempt.getAttemptedAt()).isEqualTo(now);
		assertThat(attempt.getAttemptId()).isNull();

		UUID historyId = UUID.randomUUID();
		UUID paymentId = UUID.randomUUID();
		PaymentStatusHistory history = new PaymentStatusHistory();
		history.setHistoryId(historyId);
		history.setPaymentId(paymentId);
		history.setOldStatus(PaymentStatus.INITIATED);
		history.setNewStatus(PaymentStatus.FUNDS_HELD);
		history.setReason("Hold confirmed");
		history.setActorUserId(customerId);
		history.setCorrelationId("corr-1");
		history.setChangedAt(now);

		assertThat(history.getHistoryId()).isEqualTo(historyId);
		assertThat(history.getPaymentId()).isEqualTo(paymentId);
		assertThat(history.getOldStatus()).isEqualTo(PaymentStatus.INITIATED);
		assertThat(history.getNewStatus()).isEqualTo(PaymentStatus.FUNDS_HELD);
		assertThat(history.getReason()).isEqualTo("Hold confirmed");
		assertThat(history.getActorUserId()).isEqualTo(customerId);
		assertThat(history.getCorrelationId()).isEqualTo("corr-1");
		assertThat(history.getChangedAt()).isEqualTo(now);
	}

	private Payment newPayment() {
		Payment p = Payment.create(
				UUID.randomUUID(),
				UUID.randomUUID(),
				UUID.randomUUID(),
				new BigDecimal("100.00"),
				new BigDecimal("2.50"),
				"idem-" + UUID.randomUUID(),
				VALID_HASH
		);
		p.setPaymentId(UUID.randomUUID());
		return p;
	}
}
