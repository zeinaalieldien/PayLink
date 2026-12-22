package com.paylink.paylink.events.publisher;

import com.paylink.paylink.events.model.SettlementReceivedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Forwards committed {@link SettlementReceivedEvent} domain events onto RabbitMQ without blocking upload requests.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
public class SettlementEventForwarder {

	private static final Logger log = LoggerFactory.getLogger(SettlementEventForwarder.class);

	private final PayLinkEventPublisher eventPublisher;

	public SettlementEventForwarder(PayLinkEventPublisher eventPublisher) {
		this.eventPublisher = eventPublisher;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onSettlementReceived(SettlementReceivedEvent event) {
		if (event == null) {
			return;
		}
		try {
			eventPublisher.publishSettlementReceived(event);
		} catch (RuntimeException ex) {
			log.error("Failed to publish SettlementReceivedEvent to RabbitMQ fileId={} biller={}",
					event.fileId(), event.billerCode(), ex);
		}
	}
}
