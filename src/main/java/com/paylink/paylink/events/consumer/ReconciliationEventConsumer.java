package com.paylink.paylink.events.consumer;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.events.config.EventMessagingProperties;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.reconciliation.service.ReconciliationService;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.rabbit.annotation.RabbitHandler;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * RabbitMQ consumer for the Reconciliation bounded context.
 * Processes {@link SettlementReceivedEvent} and read-only payment outcome events without modifying
 * payment records or wallet balances directly.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
@RabbitListener(
		queues = "${paylink.events.rabbitmq.reconciliation-queue:paylink.reconciliation.queue}",
		containerFactory = "paylinkRabbitListenerContainerFactory"
)
public class ReconciliationEventConsumer {

	static final String CONSUMER_NAME = "reconciliation-consumer";

	private final ReconciliationService reconciliationService;
	private final AuditService auditService;
	private final EventMessagingProperties properties;
	private final ConsumerRetryExecutor retryExecutor;

	public ReconciliationEventConsumer(
			ReconciliationService reconciliationService,
			AuditService auditService,
			EventMessagingProperties properties,
			ConsumerRetryExecutor retryExecutor
	) {
		this.reconciliationService = reconciliationService;
		this.auditService = auditService;
		this.properties = properties;
		this.retryExecutor = retryExecutor;
	}

	@RabbitHandler
	public void handleSettlementReceived(
			SettlementReceivedEvent event,
			Channel channel,
			@Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag,
			@Header(name = AmqpHeaders.MESSAGE_ID, required = false) String messageId
	) throws IOException {
		String eventId = ConsumerRetryExecutor.resolveEventId(event != null ? event.eventId() : null, messageId);
		String ref = event != null && event.fileId() != null ? event.fileId().toString() : null;
		retryExecutor.executeWithRetry(
				CONSUMER_NAME,
				eventId,
				"SettlementReceivedEvent",
				ref,
				deliveryTag,
				channel,
				() -> {
					if (event == null || event.fileId() == null || ConsumerRetryExecutor.isBlank(event.billerCode())) {
						throw new PermanentEventProcessingException(
								"SettlementReceivedEvent requires fileId and billerCode");
					}
					auditService.record(
							event.triggeredBy(),
							"SETTLEMENT_EVENT_CONSUMED",
							"SETTLEMENT_FILE",
							event.fileId().toString(),
							"biller=" + event.billerCode()
									+ ", file=" + event.fileName()
									+ ", validRecords=" + event.validRecords()
									+ ", autoRun=" + properties.getReconciliation().isAutoRunOnSettlement()
					);
					if (properties.getReconciliation().isAutoRunOnSettlement()) {
						reconciliationService.runReconciliation(event.fileId(), event.triggeredBy());
					}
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
					auditService.record(
							null,
							"RECONCILIATION_PAYMENT_COMPLETED_OBSERVED",
							"PAYMENT",
							event.paymentReference(),
							"customerId=" + event.customerId()
									+ ", biller=" + event.billerName()
									+ ", totalAmount=" + event.totalAmount()
									+ ", billerRef=" + event.billerReference()
					);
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
					auditService.record(
							null,
							"RECONCILIATION_PAYMENT_FAILED_OBSERVED",
							"PAYMENT",
							event.paymentReference(),
							"customerId=" + event.customerId()
									+ ", biller=" + event.billerName()
									+ ", totalAmount=" + event.totalAmount()
									+ ", refunded=" + event.refunded()
					);
				}
		);
	}
}
