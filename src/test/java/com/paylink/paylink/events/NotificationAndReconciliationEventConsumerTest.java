package com.paylink.paylink.events;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.events.config.EventMessagingProperties;
import com.paylink.paylink.events.consumer.ConsumerRetryExecutor;
import com.paylink.paylink.events.consumer.NotificationEventConsumer;
import com.paylink.paylink.events.consumer.ReconciliationEventConsumer;
import com.paylink.paylink.events.idempotency.BrokerEventDeduplicationService;
import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.event.PaymentNotificationPort;
import com.paylink.paylink.notifications.event.PaymentStatusChangedEvent;
import com.paylink.paylink.reconciliation.service.ReconciliationService;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying manual ack, duplicate event protection, retry behavior, and DLQ rejection
 * in {@link NotificationEventConsumer} and {@link ReconciliationEventConsumer}.
 */
@ExtendWith(MockitoExtension.class)
class NotificationAndReconciliationEventConsumerTest {

	@Mock
	private BrokerEventDeduplicationService deduplicationService;

	@Mock
	private PaymentNotificationPort paymentNotificationPort;

	@Mock
	private ReconciliationService reconciliationService;

	@Mock
	private AuditService auditService;

	@Mock
	private Channel channel;

	private EventMessagingProperties properties;
	private NotificationEventConsumer notificationConsumer;
	private ReconciliationEventConsumer reconciliationConsumer;

	@BeforeEach
	void setUp() {
		properties = new EventMessagingProperties();
		properties.getConsumer().setMaxAttempts(3);
		properties.getConsumer().setRetryDelayMs(0);

		ConsumerRetryExecutor retryExecutor = new ConsumerRetryExecutor(deduplicationService, properties);
		notificationConsumer = new NotificationEventConsumer(paymentNotificationPort, retryExecutor);
		reconciliationConsumer = new ReconciliationEventConsumer(reconciliationService, auditService, properties, retryExecutor);
	}

	@Test
	void notificationConsumerAcksValidPaymentCompletedEvent() throws Exception {
		when(deduplicationService.isAlreadyProcessed(anyString(), eq("evt-comp-10"))).thenReturn(false);
		when(paymentNotificationPort.notifyPaymentStatus(any()))
				.thenReturn(new NotificationDispatchSummary("PAY-10", NotificationType.PAYMENT_COMPLETED, 3, 0, List.of()));

		PaymentCompletedEvent event = new PaymentCompletedEvent(
				"evt-comp-10",
				UUID.randomUUID(),
				"PAY-10",
				UUID.randomUUID(),
				UUID.randomUUID(),
				"ElectroCo",
				new BigDecimal("100.00"),
				BigDecimal.ZERO,
				new BigDecimal("100.00"),
				"EGP",
				"BLR-10",
				Instant.now()
		);

		notificationConsumer.handlePaymentCompleted(event, channel, 7L, "evt-comp-10");

		ArgumentCaptor<PaymentStatusChangedEvent> captor = ArgumentCaptor.forClass(PaymentStatusChangedEvent.class);
		verify(paymentNotificationPort).notifyPaymentStatus(captor.capture());
		assertThat(captor.getValue().paymentReference()).isEqualTo("PAY-10");
		assertThat(captor.getValue().status()).isEqualTo(PaymentLifecycleStatus.COMPLETED);
		verify(deduplicationService).markIfFirstProcessing(anyString(), eq("evt-comp-10"), eq("PaymentCompletedEvent"), eq("PAY-10"));
		verify(channel).basicAck(7L, false);
		verify(channel, never()).basicNack(7L, false, false);
	}

	@Test
	void notificationConsumerSkipsDuplicateEventDeliveryAndStillAcks() throws Exception {
		when(deduplicationService.isAlreadyProcessed(anyString(), eq("evt-dup-1"))).thenReturn(true);

		NotificationRequestedEvent duplicate = new NotificationRequestedEvent(
				"evt-dup-1",
				"PAY-DUP-1",
				UUID.randomUUID(),
				"AquaCo",
				new BigDecimal("40.00"),
				"EGP",
				PaymentLifecycleStatus.FAILED,
				"Gateway down",
				Instant.now()
		);

		notificationConsumer.handleNotificationRequested(duplicate, channel, 11L, "evt-dup-1");

		verify(paymentNotificationPort, never()).notifyPaymentStatus(any());
		verify(channel).basicAck(11L, false);
	}

	@Test
	void notificationConsumerRetriesTransientFailureAndSucceedsOnThirdAttempt() throws Exception {
		when(deduplicationService.isAlreadyProcessed(anyString(), eq("evt-retry-3"))).thenReturn(false);
		when(paymentNotificationPort.notifyPaymentStatus(any()))
				.thenThrow(new IllegalStateException("Transient DB contention 1"))
				.thenThrow(new IllegalStateException("Transient DB contention 2"))
				.thenReturn(new NotificationDispatchSummary("PAY-RT-3", NotificationType.PAYMENT_FAILED, 3, 0, List.of()));

		PaymentFailedEvent event = new PaymentFailedEvent(
				"evt-retry-3",
				UUID.randomUUID(),
				"PAY-RT-3",
				UUID.randomUUID(),
				UUID.randomUUID(),
				"TopUpNet",
				new BigDecimal("25.00"),
				BigDecimal.ZERO,
				new BigDecimal("25.00"),
				"EGP",
				"Biller timeout",
				true,
				Instant.now()
		);

		notificationConsumer.handlePaymentFailed(event, channel, 19L, "evt-retry-3");

		verify(paymentNotificationPort, times(3)).notifyPaymentStatus(any());
		verify(deduplicationService).markIfFirstProcessing(anyString(), eq("evt-retry-3"), eq("PaymentFailedEvent"), eq("PAY-RT-3"));
		verify(channel).basicAck(19L, false);
		verify(channel, never()).basicNack(19L, false, false);
	}

	@Test
	void notificationConsumerDeadLettersAfterExhaustingRetries() throws Exception {
		when(deduplicationService.isAlreadyProcessed(anyString(), eq("evt-dead-1"))).thenReturn(false);
		doThrow(new RuntimeException("Persistent outage"))
				.when(paymentNotificationPort).notifyPaymentStatus(any());

		NotificationRequestedEvent event = new NotificationRequestedEvent(
				"evt-dead-1",
				"PAY-DEAD-1",
				UUID.randomUUID(),
				"ElectroCo",
				new BigDecimal("99.00"),
				"EGP",
				PaymentLifecycleStatus.COMPLETED,
				null,
				Instant.now()
		);

		notificationConsumer.handleNotificationRequested(event, channel, 23L, "evt-dead-1");

		verify(paymentNotificationPort, times(3)).notifyPaymentStatus(any());
		verify(deduplicationService, never()).markIfFirstProcessing(anyString(), anyString(), anyString(), anyString());
		verify(channel, never()).basicAck(23L, false);
		verify(channel).basicNack(23L, false, false);
	}

	@Test
	void notificationConsumerDeadLettersInvalidPayloadWithoutRetries() throws Exception {
		when(deduplicationService.isAlreadyProcessed(anyString(), eq("evt-bad-1"))).thenReturn(false);

		PaymentCompletedEvent invalid = new PaymentCompletedEvent(
				"evt-bad-1",
				UUID.randomUUID(),
				"   ",
				UUID.randomUUID(),
				UUID.randomUUID(),
				"ElectroCo",
				new BigDecimal("10.00"),
				BigDecimal.ZERO,
				new BigDecimal("10.00"),
				"EGP",
				null,
				Instant.now()
		);

		notificationConsumer.handlePaymentCompleted(invalid, channel, 31L, "evt-bad-1");

		verify(paymentNotificationPort, never()).notifyPaymentStatus(any());
		verify(channel).basicNack(31L, false, false);
	}

	@Test
	void reconciliationConsumerRecordsAuditAndOptionallyRunsReconciliation() throws Exception {
		properties.getReconciliation().setAutoRunOnSettlement(true);
		when(deduplicationService.isAlreadyProcessed(anyString(), eq("evt-rec-1"))).thenReturn(false);

		UUID fileId = UUID.randomUUID();
		UUID actorId = UUID.randomUUID();
		SettlementReceivedEvent event = new SettlementReceivedEvent(
				"evt-rec-1",
				fileId,
				UUID.randomUUID(),
				"ELECTROCO",
				"elec.csv",
				"hash-xyz",
				LocalDate.of(2026, 4, 15),
				5,
				5,
				0,
				0,
				actorId,
				Instant.now()
		);

		reconciliationConsumer.handleSettlementReceived(event, channel, 41L, "evt-rec-1");

		verify(auditService).record(eq(actorId), eq("SETTLEMENT_EVENT_CONSUMED"), eq("SETTLEMENT_FILE"),
				eq(fileId.toString()), anyString());
		verify(reconciliationService).runReconciliation(fileId, actorId);
		verify(channel).basicAck(41L, false);
	}
}
