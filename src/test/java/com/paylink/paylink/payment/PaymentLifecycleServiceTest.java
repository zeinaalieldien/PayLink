package com.paylink.paylink.payment;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.entity.PaymentStatusHistory;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import com.paylink.paylink.payment.service.PaymentCreationResult;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletTransactionStatus;
import com.paylink.paylink.wallet.entity.WalletTransactionType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentLifecycleServiceTest {

	@Mock
	private PaymentRepository paymentRepository;
	@Mock
	private PaymentStatusHistoryRepository historyRepository;
	@Mock
	private WalletService walletService;
	@Mock
	private AuditService auditService;

	private PaymentLifecycleService lifecycleService;
	private UUID customerId;
	private UUID walletId;
	private UUID billerId;
	private UUID serviceId;

	@BeforeEach
	void setUp() {
		lifecycleService = new PaymentLifecycleService(
				paymentRepository, historyRepository, walletService, auditService
		);
		customerId = UUID.randomUUID();
		walletId = UUID.randomUUID();
		billerId = UUID.randomUUID();
		serviceId = UUID.randomUUID();
	}

	@Test
	void createsPaymentAsInitiatedAndSupportsDuplicateIdempotentCreation() {
		when(paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, "pay-key-1")).thenReturn(Optional.empty());
		when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> {
			Payment p = inv.getArgument(0);
			p.setPaymentId(UUID.randomUUID());
			return p;
		});

		PaymentCreationResult createdResult = lifecycleService.createPayment(
				customerId, billerId, serviceId, new BigDecimal("200.00"), new BigDecimal("2.50"), "pay-key-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);

		Payment created = createdResult.payment();
                assertThat(createdResult.created()).isTrue();
                assertThat(created.getStatus()).isEqualTo(PaymentStatus.INITIATED);
		assertThat(created.getTotalAmount()).isEqualByComparingTo("202.50");
		verify(historyRepository).save(any(PaymentStatusHistory.class));

		when(paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, "pay-key-1")).thenReturn(Optional.of(created));
		PaymentCreationResult replayedResult = lifecycleService.createPayment(
				customerId, billerId, serviceId, new BigDecimal("200.00"), new BigDecimal("2.50"), "pay-key-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		Payment replayed = replayedResult.payment();
                assertThat(replayedResult.created()).isFalse();
                assertThat(replayed.getPaymentId()).isEqualTo(created.getPaymentId());
		verify(paymentRepository, times(1)).saveAndFlush(any(Payment.class));
	}

	@Test
	void duplicateStatusUpdatesDoNotRepeatWalletFinancialOperations() {
		UUID paymentId = UUID.randomUUID();
		Payment payment = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("100.00"), new BigDecimal("2.50"), "pay-dup-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		payment.setPaymentId(paymentId);

		when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
		when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

		UUID holdTxId = UUID.randomUUID();
		when(walletService.holdFunds(eq(customerId), any(), eq("pay-hold:pay-dup-1")))
				.thenReturn(walletOp(holdTxId, WalletTransactionType.HOLD, "102.50"));

		// Hold funds twice -> WalletService.holdFunds called only once
		lifecycleService.holdFunds(paymentId, customerId);
		lifecycleService.holdFunds(paymentId, customerId);
		verify(walletService, times(1)).holdFunds(any(), any(), any());
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FUNDS_HELD);

		// Dispatch twice -> idempotent
		lifecycleService.markSentToBiller(paymentId, customerId, "BILLER-1");
		lifecycleService.markSentToBiller(paymentId, customerId, "BILLER-1");
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SENT_TO_BILLER);

		// Complete twice -> WalletService.settleHoldWithFee called only once
		UUID settleTxId = UUID.randomUUID();
		when(walletService.settleHoldWithFee(
				eq(customerId), eq(walletId), eq(new BigDecimal("100.00")), eq(new BigDecimal("2.50")),
				eq(payment.getPaymentReference()), eq("pay-settle:" + paymentId)))
				.thenReturn(walletOp(settleTxId, WalletTransactionType.SETTLE_CAPTURE, "102.50"));

		lifecycleService.markCompleted(paymentId, customerId, "BILLER-1");
		lifecycleService.markCompleted(paymentId, customerId, "BILLER-1");
		verify(walletService, times(1)).settleHoldWithFee(any(), any(), any(), any(), any(), any());
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(payment.isFundsHeld()).isFalse();
	}

	@Test
	void failedPaymentReleasesHoldOnlyOnceAndBecomesRefunded() {
		UUID paymentId = UUID.randomUUID();
		Payment payment = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("80.00"), new BigDecimal("2.50"), "pay-fail-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		payment.setPaymentId(paymentId);
		payment.markFundsHeld(walletId, UUID.randomUUID());
		payment.markSentToBiller("BILLER-2");

		when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
		when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

		// Mark FAILED: held funds are still held until wallet release is executed
		lifecycleService.markFailed(paymentId, customerId, "Subscriber not found");
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
		assertThat(payment.isFundsHeld()).isTrue();
		verify(walletService, never()).releaseHold(any(), any(), any());

		// Release hold and confirm REFUNDED twice -> releaseHold called once
		UUID releaseTxId = UUID.randomUUID();
		when(walletService.releaseHold(eq(customerId), any(), eq("pay-release:" + paymentId)))
				.thenReturn(walletOp(releaseTxId, WalletTransactionType.RELEASE_HOLD, "82.50"));

		lifecycleService.refundFailedPayment(paymentId, customerId, "Subscriber not found");
		lifecycleService.refundFailedPayment(paymentId, customerId, "Subscriber not found");

		verify(walletService, times(1)).releaseHold(any(), any(), any());
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(payment.isFundsHeld()).isFalse();
		assertThat(payment.getReleaseTransactionId()).isEqualTo(releaseTxId);
	}

	@Test
	void unknownPaymentRetainsHoldAndRejectsDirectRefundUntilResolved() {
		UUID paymentId = UUID.randomUUID();
		Payment payment = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("50.00"), new BigDecimal("1.00"), "pay-unk-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		payment.setPaymentId(paymentId);
		payment.markFundsHeld(walletId, UUID.randomUUID());
		payment.markSentToBiller("BILLER-UNK");

		when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
		when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

		lifecycleService.markUnknown(paymentId, customerId, "10s timeout", Instant.now().plusSeconds(60));
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
		assertThat(payment.isFundsHeld()).isTrue();
		assertThat(payment.getRetryCount()).isZero();
		Instant initialTimedOutAt = payment.getTimedOutAt();
		assertThat(initialTimedOutAt).isNotNull();

		// Retry update while UNKNOWN increments retry count and keeps hold
		lifecycleService.markUnknown(paymentId, customerId, "Retry 1 still timeout", Instant.now().plusSeconds(300));
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
		assertThat(payment.isFundsHeld()).isTrue();
		assertThat(payment.getRetryCount()).isEqualTo(1);
		assertThat(payment.getTimedOutAt()).isEqualTo(initialTimedOutAt);

		// Attempting refund while UNKNOWN is rejected and never touches WalletService
		assertThatThrownBy(() -> lifecycleService.refundFailedPayment(paymentId, customerId, "Cannot refund unknown"))
				.isInstanceOf(InvalidPaymentTransitionException.class);
		verifyNoInteractions(walletService);
	}

	@Test
	void completedCannotBeFailedAndRejectedCannotBeCompletedWithoutWalletCalls() {
		UUID completedId = UUID.randomUUID();
		Payment completed = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("50.00"), BigDecimal.ZERO, "pay-comp-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		completed.setPaymentId(completedId);
		completed.markFundsHeld(walletId, UUID.randomUUID());
		completed.markSentToBiller("REF-C");
		completed.markCompleted(UUID.randomUUID(), "REF-C");

		when(paymentRepository.findById(completedId)).thenReturn(Optional.of(completed));
		assertThatThrownBy(() -> lifecycleService.markFailed(completedId, customerId, "Cannot fail"))
				.isInstanceOf(InvalidPaymentTransitionException.class);

		UUID rejectedId = UUID.randomUUID();
		Payment rejected = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("50.00"), BigDecimal.ZERO, "pay-rej-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		rejected.setPaymentId(rejectedId);
		rejected.markRejected("Insufficient balance");

		when(paymentRepository.findById(rejectedId)).thenReturn(Optional.of(rejected));
		assertThatThrownBy(() -> lifecycleService.markCompleted(rejectedId, customerId, "REF-R"))
				.isInstanceOf(InvalidPaymentTransitionException.class);

		verifyNoInteractions(walletService);
	}

	@Test
	void supportsSupportRefundOnCompletedPaymentIdempotentlyAndRejectsNonCompleted() {
		UUID supportId = UUID.randomUUID();
		UUID paymentId = UUID.randomUUID();
		Payment completed = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("120.00"), new BigDecimal("2.50"),
				"pay-sup-ref-1", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		completed.setPaymentId(paymentId);
		completed.markFundsHeld(walletId, UUID.randomUUID());
		completed.markSentToBiller("BILLER-SUP");
		completed.markCompleted(UUID.randomUUID(), "BILLER-SUP");

		when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(completed));
		when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

		UUID refundTxId = UUID.randomUUID();
		when(walletService.refundSettled(eq(supportId), any(), eq("pay-refund:" + paymentId)))
				.thenReturn(walletOp(refundTxId, WalletTransactionType.REFUND, "122.50"));

		Payment refunded = lifecycleService.refundCompletedPayment(paymentId, supportId, "  ");
		assertThat(refunded.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(refunded.getRefundTransactionId()).isEqualTo(refundTxId);

		// Duplicate refund call returns existing REFUNDED payment without repeating wallet credit
		Payment duplicate = lifecycleService.refundCompletedPayment(paymentId, supportId, "Duplicate");
		assertThat(duplicate.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		verify(walletService, times(1)).refundSettled(any(), any(), any());

		// Non-completed payment cannot be settlement-refunded
		UUID initiatedId = UUID.randomUUID();
		Payment initiated = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("50.00"), BigDecimal.ZERO,
				"pay-init-ref", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		initiated.setPaymentId(initiatedId);
		when(paymentRepository.findById(initiatedId)).thenReturn(Optional.of(initiated));
		assertThatThrownBy(() -> lifecycleService.refundCompletedPayment(initiatedId, supportId, "Invalid"))
				.isInstanceOf(InvalidPaymentTransitionException.class);
	}

	@Test
	void rejectsInvalidCreationInputsHashConflictsAndMissingPayments() {
		assertThatThrownBy(() -> lifecycleService.createPayment(
				null, billerId, serviceId, BigDecimal.TEN, BigDecimal.ZERO, "k",
				"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
				.isInstanceOf(com.paylink.paylink.common.exception.InvalidOperationException.class);

		assertThatThrownBy(() -> lifecycleService.createPayment(
				customerId, billerId, serviceId, BigDecimal.TEN, BigDecimal.ZERO, " ",
				"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
				.isInstanceOf(com.paylink.paylink.common.exception.InvalidOperationException.class);

		assertThatThrownBy(() -> lifecycleService.createPayment(
				customerId, billerId, serviceId, BigDecimal.TEN, BigDecimal.ZERO, "k", "bad-hash"))
				.isInstanceOf(com.paylink.paylink.common.exception.InvalidOperationException.class);

		Payment existing = Payment.create(
				customerId, billerId, serviceId, new BigDecimal("50.00"), BigDecimal.ZERO,
				"k-conflict", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		when(paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, "k-conflict"))
				.thenReturn(Optional.of(existing));

		assertThatThrownBy(() -> lifecycleService.createPayment(
				customerId, billerId, serviceId, new BigDecimal("50.00"), BigDecimal.ZERO,
				"k-conflict", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"))
				.isInstanceOf(com.paylink.paylink.common.exception.IdempotencyConflictException.class);

		UUID missingId = UUID.randomUUID();
		when(paymentRepository.findById(missingId)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> lifecycleService.getPayment(missingId))
				.isInstanceOf(com.paylink.paylink.common.exception.ResourceNotFoundException.class);
		assertThatThrownBy(() -> lifecycleService.getStatusHistory(missingId))
				.isInstanceOf(com.paylink.paylink.common.exception.ResourceNotFoundException.class);
	}

	private WalletOperationResponse walletOp(UUID txId, WalletTransactionType type, String amount) {
		return new WalletOperationResponse(
				txId,
				type,
				walletId,
				walletId,
				new BigDecimal(amount),
				"PAY-REF",
				WalletTransactionStatus.COMPLETED,
				new BigDecimal("100.00"),
				new BigDecimal(amount),
				Instant.now()
		);
	}
}
