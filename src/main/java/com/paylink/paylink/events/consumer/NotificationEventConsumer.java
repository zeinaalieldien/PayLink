package com.paylink.paylink.events.consumer;

import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.publisher.PaymentEventForwarder;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.event.PaymentNotificationPort;
import com.paylink.paylink.notifications.event.PaymentStatusChangedEvent;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * RabbitMQ consumer for the Notifications bounded context.
 * Consumes payment and notification events from {@code paylink.notifications.queue} using manual acknowledgments,
 * duplicate event protection, bounded retry handling, and DLQ routing.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
@RabbitListener(
		queues = "${paylink.events.rabbitmq.notifications-queue:paylink.notifications.queue}",
		containerFactory = "paylinkRabbitListenerContainerFactory"
)
public class NotificationEventConsumer {

	static final String CONSUMER_NAME = "notifications-consumer";

	private final PaymentNotificationPort paymentNotificationPort;
	private final ConsumerRetryExecutor retryExecutor;

	public NotificationEventConsumer(
			PaymentNotificationPort paymentNotificationPort,
			ConsumerRetryExecutor retryExecutor
	) {
		this.paymentNotificationPort = paymentNotificationPort;
		this.retryExecutor = retryExecutor;
	}

	@RabbitHandler
	public void handleNotificationRequested(
			NotificationRequestedEvent event,
			Channel channel,
			@Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag,
			@Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId
	) throws IOException {
		String eventId = ConsumerRetryExecutor.resolveEventId(event != null ? event.eventId() : null, messageId);
		String ref = event != null ? event.paymentReference() : null;
		retryExecutor.executeWithRetry(
				CONSUMER_NAME,
				eventId,
				"NotificationRequestedEvent",
				ref,
				deliveryTag,
				channel,
				() -> {
					if (event == null || ConsumerRetryExecutor.isBlank(event.paymentReference()) || event.status() == null) {
						throw new PermanentEventProcessingException(
								"NotificationRequestedEvent requires paymentReference and status");
					}
					paymentNotificationPort.notifyPaymentStatus(new PaymentStatusChangedEvent(
							event.paymentReference(),
							event.customerId(),
							null,
							null,
							null,
							event.billerName(),
							defaultZero(event.amount()),
							event.currency(),
							event.status(),
							event.failureReason(),
							null,
							event.occurredAt()
					));
				}
		);
	}

	@RabbitHandler
	public void handlePaymentCompleted(
			PaymentCompletedEvent event,
			Channel channel,
			@Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag,
			@Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId
	) throws IOException {
		String eventId = ConsumerRetryExecutor.resolveEventId(event != null ? event.eventId() : null, messageId);
		String ref = event != null ? event.paymentReference() : null;
		retryExecutor.executeWithRetry(
				CONSUMER_NAME,
				eventId,
				"PaymentCompletedEvent",
				ref,
				deliveryTag,
				channel,
				() -> {
					if (event == null || ConsumerRetryExecutor.isBlank(event.paymentReference())) {
						throw new PermanentEventProcessingException(
								"PaymentCompletedEvent requires non-blank paymentReference");
					}
					BigDecimal amount = event.totalAmount() != null ? event.totalAmount() : defaultZero(event.amount());
					paymentNotificationPort.notifyPaymentStatus(new PaymentStatusChangedEvent(
							event.paymentReference(),
							event.customerId(),
							null,
							null,
							null,
							event.billerName(),
							amount,
							event.currency(),
							PaymentLifecycleStatus.COMPLETED,
							null,
							null,
							event.occurredAt()
					));
				}
		);
	}

	@RabbitHandler
	public void handlePaymentFailed(
			PaymentFailedEvent event,
			Channel channel,
			@Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag,
			@Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId
	) throws IOException {
		String eventId = ConsumerRetryExecutor.resolveEventId(event != null ? event.eventId() : null, messageId);
		String ref = event != null ? event.paymentReference() : null;
		retryExecutor.executeWithRetry(
				CONSUMER_NAME,
				eventId,
				"PaymentFailedEvent",
				ref,
				deliveryTag,
				channel,
				() -> {
					if (event == null || ConsumerRetryExecutor.isBlank(event.paymentReference())) {
						throw new PermanentEventProcessingException(
								"PaymentFailedEvent requires non-blank paymentReference");
					}
					BigDecimal amount = event.totalAmount() != null ? event.totalAmount() : defaultZero(event.amount());
					paymentNotificationPort.notifyPaymentStatus(new PaymentStatusChangedEvent(
							event.paymentReference(),
							event.customerId(),
							null,
							null,
							null,
							event.billerName(),
							amount,
							event.currency(),
							PaymentLifecycleStatus.FAILED,
							event.reason(),
							null,
							event.occurredAt()
					));
				}
		);
	}

	@RabbitHandler
	public void handlePaymentStatusChanged(
			com.paylink.paylink.payment.event.PaymentStatusChangedEvent event,
			Channel channel,
			@Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag,
			@Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId
	) throws IOException {
		String ref = event != null ? event.paymentReference() : null;
		String fallbackId = (ref != null && event.newStatus() != null)
				? "status-" + ref + "-" + event.newStatus().name() + "-"
						+ (event.occurredAt() != null ? event.occurredAt() : Instant.EPOCH)
				: null;
		String eventId = ConsumerRetryExecutor.resolveEventId(messageId, fallbackId);
		retryExecutor.executeWithRetry(
				CONSUMER_NAME,
				eventId,
				"PaymentStatusChangedEvent",
				ref,
				deliveryTag,
				channel,
				() -> {
					if (event == null || ConsumerRetryExecutor.isBlank(event.paymentReference()) || event.newStatus() == null) {
						throw new PermanentEventProcessingException(
								"PaymentStatusChangedEvent requires paymentReference and newStatus");
					}
					PaymentLifecycleStatus targetStatus = PaymentEventForwarder.mapNotificationStatus(
							event.oldStatus(), event.newStatus(), event.reason());
					if (targetStatus == null) {
						return;
					}
					paymentNotificationPort.notifyPaymentStatus(new PaymentStatusChangedEvent(
							event.paymentReference(),
							event.customerId(),
							null,
							null,
							null,
							null,
							defaultZero(event.totalAmount()),
							null,
							targetStatus,
							targetStatus == PaymentLifecycleStatus.FAILED ? event.reason() : null,
							null,
							event.occurredAt()
					));
				}
		);
	}

	private BigDecimal defaultZero(BigDecimal value) {
		return value != null ? value : BigDecimal.ZERO;
	}
}
