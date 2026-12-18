package com.paylink.paylink.events.publisher;

import com.paylink.paylink.events.config.EventMessagingProperties;
import com.paylink.paylink.events.config.EventTopologyConstants;
import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Publishes persistent PayLink domain events to the {@code paylink.events} RabbitMQ topic exchange.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
public class RabbitPayLinkEventPublisher implements PayLinkEventPublisher {

	private static final Logger log = LoggerFactory.getLogger(RabbitPayLinkEventPublisher.class);

	private final RabbitTemplate rabbitTemplate;
	private final EventMessagingProperties properties;

	public RabbitPayLinkEventPublisher(
			@Qualifier("paylinkRabbitTemplate") RabbitTemplate rabbitTemplate,
			EventMessagingProperties properties
	) {
		this.rabbitTemplate = rabbitTemplate;
		this.properties = properties;
	}

	@Override
	public void publishPaymentCompleted(PaymentCompletedEvent event) {
		if (event == null) {
			return;
		}
		publish(EventTopologyConstants.ROUTING_PAYMENT_COMPLETED, event.eventId(), event.paymentReference(), event);
	}

	@Override
	public void publishPaymentFailed(PaymentFailedEvent event) {
		if (event == null) {
			return;
		}
		publish(EventTopologyConstants.ROUTING_PAYMENT_FAILED, event.eventId(), event.paymentReference(), event);
	}

	@Override
	public void publishPaymentStatusChanged(PaymentStatusChangedEvent event) {
		if (event == null) {
			return;
		}
		String messageId = "status-" + safeRef(event.paymentReference()) + "-"
				+ (event.newStatus() != null ? event.newStatus().name() : "UNKNOWN")
				+ "-" + UUID.randomUUID();
		publish(EventTopologyConstants.ROUTING_PAYMENT_STATUS_CHANGED, messageId, event.paymentReference(), event);
	}

	@Override
	public void publishNotificationRequested(NotificationRequestedEvent event) {
		if (event == null) {
			return;
		}
		publish(EventTopologyConstants.ROUTING_NOTIFICATION_REQUESTED, event.eventId(), event.paymentReference(), event);
	}

	@Override
	public void publishSettlementReceived(SettlementReceivedEvent event) {
		if (event == null) {
			return;
		}
		String ref = event.fileId() != null ? event.fileId().toString() : event.fileName();
		publish(EventTopologyConstants.ROUTING_SETTLEMENT_RECEIVED, event.eventId(), ref, event);
	}

	private void publish(String routingKey, String eventId, String referenceKey, Object payload) {
		String messageId = (eventId == null || eventId.isBlank()) ? UUID.randomUUID().toString() : eventId.trim();
		String exchange = properties.getRabbitmq().getExchange();
		rabbitTemplate.convertAndSend(exchange, routingKey, payload, message -> {
			message.getMessageProperties().setMessageId(messageId);
			message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
			if (referenceKey != null && !referenceKey.isBlank()) {
				message.getMessageProperties().setCorrelationId(referenceKey);
			}
			return message;
		});
		log.debug("Published RabbitMQ event routingKey={} messageId={} ref={}", routingKey, messageId, referenceKey);
	}

	private String safeRef(String ref) {
		return (ref == null || ref.isBlank()) ? "unknown" : ref.trim();
	}
}
