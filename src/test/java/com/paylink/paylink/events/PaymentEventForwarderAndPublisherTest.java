package com.paylink.paylink.events;

import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.events.config.EventMessagingProperties;
import com.paylink.paylink.events.config.EventTopologyConstants;
import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.events.publisher.PayLinkEventPublisher;
import com.paylink.paylink.events.publisher.PaymentEventForwarder;
import com.paylink.paylink.events.publisher.RabbitPayLinkEventPublisher;
import com.paylink.paylink.events.publisher.SettlementEventForwarder;
import com.paylink.paylink.events.publisher.SpringFallbackEventPublisher;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
import com.paylink.paylink.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying RabbitMQ event publishing and after-commit domain forwarders.
 */
@ExtendWith(MockitoExtension.class)
class PaymentEventForwarderAndPublisherTest {

	@Mock
	private RabbitTemplate rabbitTemplate;

	@Mock
	private PayLinkEventPublisher eventPublisher;

	@Mock
	private PaymentRepository paymentRepository;

	@Mock
	private BillerRepository billerRepository;

	private EventMessagingProperties properties;
	private RabbitPayLinkEventPublisher rabbitPublisher;
	private PaymentEventForwarder paymentEventForwarder;
	private SettlementEventForwarder settlementEventForwarder;

	@BeforeEach
	void setUp() {
		properties = new EventMessagingProperties();
		rabbitPublisher = new RabbitPayLinkEventPublisher(rabbitTemplate, properties);
		paymentEventForwarder = new PaymentEventForwarder(eventPublisher, paymentRepository, billerRepository, "EGP");
		settlementEventForwarder = new SettlementEventForwarder(eventPublisher);
	}

	@Test
	void rabbitPublisherSendsPersistentMessagesToConfiguredExchangeAndRoutingKeys() {
		UUID paymentId = UUID.randomUUID();
		UUID customerId = UUID.randomUUID();
		PaymentCompletedEvent completed = new PaymentCompletedEvent(
				"evt-comp-1",
				paymentId,
				"PAY-PUB-100",
				customerId,
				UUID.randomUUID(),
				"ElectroCo",
				new BigDecimal("100.00"),
				new BigDecimal("2.50"),
				new BigDecimal("102.50"),
				"EGP",
				"BLR-100",
				Instant.now()
		);

		rabbitPublisher.publishPaymentCompleted(completed);

		ArgumentCaptor<MessagePostProcessor> processorCaptor = ArgumentCaptor.forClass(MessagePostProcessor.class);
		verify(rabbitTemplate).convertAndSend(
				eq(EventTopologyConstants.EVENTS_EXCHANGE),
				eq(EventTopologyConstants.ROUTING_PAYMENT_COMPLETED),
				eq(completed),
				processorCaptor.capture()
		);

		Message processed = processorCaptor.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
		assertThat(processed.getMessageProperties().getMessageId()).isEqualTo("evt-comp-1");
		assertThat(processed.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
		assertThat(processed.getMessageProperties().getCorrelationId()).isEqualTo("PAY-PUB-100");
	}

	@Test
	void paymentForwarderPublishesCompletedStatusAndNotificationEvents() {
		UUID paymentId = UUID.randomUUID();
		UUID customerId = UUID.randomUUID();
		UUID billerId = UUID.randomUUID();

		Payment payment = mock(Payment.class);
		when(payment.getBillerId()).thenReturn(billerId);
		when(payment.getAmount()).thenReturn(new BigDecimal("200.00"));
		when(payment.getFeeAmount()).thenReturn(new BigDecimal("5.00"));
		when(paymentRepository.findById(paymentId)).thenReturn(Optional.of(payment));

		Biller biller = new Biller();
		biller.setName("ElectroCo");
		when(billerRepository.findById(billerId)).thenReturn(Optional.of(biller));

		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				paymentId,
				"PAY-FWD-200",
				customerId,
				PaymentStatus.SENT_TO_BILLER,
				PaymentStatus.COMPLETED,
				new BigDecimal("205.00"),
				"BILLER-200",
				"Paid",
				Instant.now()
		);

		paymentEventForwarder.onPaymentStatusChanged(event);

		verify(eventPublisher).publishPaymentStatusChanged(event);

		ArgumentCaptor<PaymentCompletedEvent> completedCaptor = ArgumentCaptor.forClass(PaymentCompletedEvent.class);
		verify(eventPublisher).publishPaymentCompleted(completedCaptor.capture());
		assertThat(completedCaptor.getValue().paymentReference()).isEqualTo("PAY-FWD-200");
		assertThat(completedCaptor.getValue().billerName()).isEqualTo("ElectroCo");
		assertThat(completedCaptor.getValue().totalAmount()).isEqualByComparingTo("205.00");

		ArgumentCaptor<NotificationRequestedEvent> notifCaptor = ArgumentCaptor.forClass(NotificationRequestedEvent.class);
		verify(eventPublisher).publishNotificationRequested(notifCaptor.capture());
		assertThat(notifCaptor.getValue().status()).isEqualTo(PaymentLifecycleStatus.COMPLETED);
		verify(eventPublisher, never()).publishPaymentFailed(any());
	}

	@Test
	void paymentForwarderPublishesFailedEventForFailedAndRefundedAsyncTransitions() {
		UUID paymentId = UUID.randomUUID();
		UUID customerId = UUID.randomUUID();
		PaymentStatusChangedEvent refundedAfterBiller = new PaymentStatusChangedEvent(
				paymentId,
				"PAY-FAIL-300",
				customerId,
				PaymentStatus.SENT_TO_BILLER,
				PaymentStatus.REFUNDED,
				new BigDecimal("75.00"),
				null,
				"Biller callback failure",
				Instant.now()
		);

		paymentEventForwarder.onPaymentStatusChanged(refundedAfterBiller);

		ArgumentCaptor<PaymentFailedEvent> failedCaptor = ArgumentCaptor.forClass(PaymentFailedEvent.class);
		verify(eventPublisher).publishPaymentFailed(failedCaptor.capture());
		assertThat(failedCaptor.getValue().refunded()).isTrue();
		assertThat(failedCaptor.getValue().reason()).isEqualTo("Biller callback failure");

		ArgumentCaptor<NotificationRequestedEvent> notifCaptor = ArgumentCaptor.forClass(NotificationRequestedEvent.class);
		verify(eventPublisher).publishNotificationRequested(notifCaptor.capture());
		assertThat(notifCaptor.getValue().status()).isEqualTo(PaymentLifecycleStatus.FAILED);
	}

	@Test
	void brokerOutageNeverBreaksPaymentLifecycleEventForwarding() {
		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				UUID.randomUUID(),
				"PAY-OUTAGE-1",
				UUID.randomUUID(),
				PaymentStatus.SENT_TO_BILLER,
				PaymentStatus.COMPLETED,
				new BigDecimal("50.00"),
				"BLR-1",
				"OK",
				Instant.now()
		);
		doThrow(new AmqpConnectException(new RuntimeException("Broker down")))
				.when(eventPublisher).publishPaymentStatusChanged(any());

		assertThatCode(() -> paymentEventForwarder.onPaymentStatusChanged(event)).doesNotThrowAnyException();
	}

	@Test
	void settlementForwarderPublishesSettlementReceivedEvent() {
		SettlementReceivedEvent event = new SettlementReceivedEvent(
				"evt-set-1",
				UUID.randomUUID(),
				UUID.randomUUID(),
				"ELECTROCO",
				"settlement.csv",
				"hash-1",
				LocalDate.of(2026, 4, 15),
				10,
				10,
				0,
				0,
				UUID.randomUUID(),
				Instant.now()
		);

		settlementEventForwarder.onSettlementReceived(event);

		verify(eventPublisher).publishSettlementReceived(event);
	}

	@Test
	void springFallbackPublisherHandlesAllEventsGracefullyWithoutBroker() {
		SpringFallbackEventPublisher fallback = new SpringFallbackEventPublisher();
		assertThatCode(() -> {
			fallback.publishPaymentCompleted(null);
			fallback.publishPaymentFailed(null);
			fallback.publishPaymentStatusChanged(null);
			fallback.publishNotificationRequested(null);
			fallback.publishSettlementReceived(null);
		}).doesNotThrowAnyException();
	}
}
