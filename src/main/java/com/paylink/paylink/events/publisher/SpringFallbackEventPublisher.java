package com.paylink.paylink.events.publisher;

import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Safe no-op/logging {@link PayLinkEventPublisher} used when RabbitMQ publishing is explicitly disabled.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "false")
public class SpringFallbackEventPublisher implements PayLinkEventPublisher {

	private static final Logger log = LoggerFactory.getLogger(SpringFallbackEventPublisher.class);

	@Override
	public void publishPaymentCompleted(PaymentCompletedEvent event) {
		log.debug("RabbitMQ disabled; skipped broker publish for PaymentCompletedEvent ref={}",
				event != null ? event.paymentReference() : null);
	}

	@Override
	public void publishPaymentFailed(PaymentFailedEvent event) {
		log.debug("RabbitMQ disabled; skipped broker publish for PaymentFailedEvent ref={}",
				event != null ? event.paymentReference() : null);
	}

	@Override
	public void publishPaymentStatusChanged(PaymentStatusChangedEvent event) {
		log.debug("RabbitMQ disabled; skipped broker publish for PaymentStatusChangedEvent ref={}",
				event != null ? event.paymentReference() : null);
	}

	@Override
	public void publishNotificationRequested(NotificationRequestedEvent event) {
		log.debug("RabbitMQ disabled; skipped broker publish for NotificationRequestedEvent ref={}",
				event != null ? event.paymentReference() : null);
	}

	@Override
	public void publishSettlementReceived(SettlementReceivedEvent event) {
		log.debug("RabbitMQ disabled; skipped broker publish for SettlementReceivedEvent fileId={}",
				event != null ? event.fileId() : null);
	}
}
