package com.paylink.paylink.notifications.event;

import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentDomainNotificationBridgeTest {

	@Mock
	private PaymentNotificationPort notificationPort;
	@Mock
	private PaymentRepository paymentRepository;
	@Mock
	private BillerRepository billerRepository;

	private PaymentDomainNotificationBridge bridge;

	@BeforeEach
	void setUp() {
		bridge = new PaymentDomainNotificationBridge(
				notificationPort,
				paymentRepository,
				billerRepository,
				"EGP"
		);
	}

	@Test
	void bridgesCompletedPaymentWithResolvedBillerName() {
		UUID paymentId = UUID.randomUUID();
		UUID customerId = UUID.randomUUID();
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();
		Payment payment = Payment.create(
				customerId, billerId, serviceId,
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"key-1", "a".repeat(64)
		);
		payment.setPaymentId(paymentId);

		Biller biller = new Biller();
		biller.setBillerId(billerId);
		biller.setName("ElectroCo");

		when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));
		when(billerRepository.findById(billerId)).thenReturn(Optional.of(biller));
		when(notificationPort.notifyPaymentStatus(any())).thenReturn(
				new NotificationDispatchSummary("PAY-1", NotificationType.PAYMENT_COMPLETED, 3, 0, List.of())
		);

		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				paymentId, "PAY-1", customerId,
				PaymentStatus.SENT_TO_BILLER, PaymentStatus.COMPLETED,
				new BigDecimal("102.50"), "EXT-1", "Biller confirmed", Instant.now()
		));

		ArgumentCaptor<PaymentStatusChangedEvent> captor = ArgumentCaptor.forClass(PaymentStatusChangedEvent.class);
		verify(notificationPort).notifyPaymentStatus(captor.capture());
		PaymentStatusChangedEvent forwarded = captor.getValue();
		assertThat(forwarded.paymentReference()).isEqualTo("PAY-1");
		assertThat(forwarded.customerId()).isEqualTo(customerId);
		assertThat(forwarded.billerName()).isEqualTo("ElectroCo");
		assertThat(forwarded.amount()).isEqualByComparingTo("102.50");
		assertThat(forwarded.currency()).isEqualTo("EGP");
		assertThat(forwarded.status()).isEqualTo(PaymentLifecycleStatus.COMPLETED);
		assertThat(forwarded.failureReason()).isNull();
	}

	@Test
	void bridgesFailedPendingUnknownAndAsyncCallbackFailureRefunded() {
		UUID customerId = UUID.randomUUID();

		// Direct FAILED
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-FAIL", customerId,
				PaymentStatus.SENT_TO_BILLER, PaymentStatus.FAILED,
				new BigDecimal("50.00"), null, "Invalid meter", Instant.now()
		));

		// Async callback FAILED -> REFUNDED directly from SENT_TO_BILLER
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-ASYNC-FAIL", customerId,
				PaymentStatus.SENT_TO_BILLER, PaymentStatus.REFUNDED,
				new BigDecimal("50.00"), null, "Biller async callback confirmed payment failure; held funds released", Instant.now()
		));

		// Async ACCEPTED -> PENDING
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-PENDING", customerId,
				PaymentStatus.SENT_TO_BILLER, PaymentStatus.UNKNOWN,
				new BigDecimal("50.00"), null, "Payment accepted asynchronously and still being processed (ACCEPTED)", Instant.now()
		));

		// Timeout -> UNKNOWN
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-UNK", customerId,
				PaymentStatus.SENT_TO_BILLER, PaymentStatus.UNKNOWN,
				new BigDecimal("50.00"), null, "10s timeout", Instant.now()
		));

		ArgumentCaptor<PaymentStatusChangedEvent> captor = ArgumentCaptor.forClass(PaymentStatusChangedEvent.class);
		verify(notificationPort, org.mockito.Mockito.times(4)).notifyPaymentStatus(captor.capture());

		List<PaymentStatusChangedEvent> events = captor.getAllValues();
		assertThat(events.get(0).status()).isEqualTo(PaymentLifecycleStatus.FAILED);
		assertThat(events.get(0).failureReason()).isEqualTo("Invalid meter");
		assertThat(events.get(1).status()).isEqualTo(PaymentLifecycleStatus.FAILED);
		assertThat(events.get(2).status()).isEqualTo(PaymentLifecycleStatus.PENDING);
		assertThat(events.get(3).status()).isEqualTo(PaymentLifecycleStatus.UNKNOWN);
	}

	@Test
	void ignoresIntermediateStatusesAndAlreadyNotifiedRefundsAndSwallowsErrors() {
		UUID customerId = UUID.randomUUID();
		for (PaymentStatus status : List.of(
				PaymentStatus.INITIATED,
				PaymentStatus.FUNDS_HELD,
				PaymentStatus.SENT_TO_BILLER,
				PaymentStatus.REJECTED
		)) {
			bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
					null, "PAY-INT", customerId, null, status, BigDecimal.TEN, null, "step", Instant.now()
			));
		}
		// REFUNDED after FAILED (already notified on FAILED) or after COMPLETED (later support refund)
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-REF1", customerId, PaymentStatus.FAILED, PaymentStatus.REFUNDED, BigDecimal.TEN, null, "rel", Instant.now()
		));
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-REF2", customerId, PaymentStatus.COMPLETED, PaymentStatus.REFUNDED, BigDecimal.TEN, null, "sup", Instant.now()
		));
		verify(notificationPort, never()).notifyPaymentStatus(any());

		when(notificationPort.notifyPaymentStatus(any())).thenThrow(new IllegalStateException("notif failure"));
		bridge.onPaymentDomainStatusChanged(new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
				null, "PAY-ERR", customerId, PaymentStatus.SENT_TO_BILLER, PaymentStatus.COMPLETED, BigDecimal.TEN, null, "ok", Instant.now()
		));
	}
}
