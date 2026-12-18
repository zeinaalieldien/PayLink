package com.paylink.paylink.events.consumer;

import com.paylink.paylink.events.config.EventMessagingProperties;
import com.paylink.paylink.events.idempotency.BrokerEventDeduplicationService;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

/**
 * Executes RabbitMQ consumer handlers with duplicate-event protection, bounded retries,
 * explicit manual acknowledgments, and non-requeued rejections into Dead-Letter Queues (DLQ).
 */
@Component
public class ConsumerRetryExecutor {

	private static final Logger log = LoggerFactory.getLogger(ConsumerRetryExecutor.class);

	private final BrokerEventDeduplicationService deduplicationService;
	private final EventMessagingProperties properties;

	public ConsumerRetryExecutor(
			BrokerEventDeduplicationService deduplicationService,
			EventMessagingProperties properties
	) {
		this.deduplicationService = deduplicationService;
		this.properties = properties;
	}

	/**
	 * Processes one broker delivery with bounded local retry attempts before dead-lettering.
	 *
	 * @return {@code true} if acknowledged (processed or duplicate skipped), {@code false} if rejected to DLQ.
	 */
	public boolean executeWithRetry(
			String consumerName,
			String eventId,
			String eventType,
			String referenceKey,
			long deliveryTag,
			Channel channel,
			Runnable handler
	) throws IOException {
		if (deduplicationService.isAlreadyProcessed(consumerName, eventId)) {
			log.info("Skipping duplicate RabbitMQ event consumer={} type={} eventId={} ref={}",
					consumerName, eventType, eventId, referenceKey);
			ack(channel, deliveryTag);
			return true;
		}

		int maxAttempts = Math.max(1, properties.getConsumer().getMaxAttempts());
		long retryDelayMs = Math.max(0L, properties.getConsumer().getRetryDelayMs());

		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			try {
				handler.run();
				deduplicationService.markIfFirstProcessing(consumerName, eventId, eventType, referenceKey);
				ack(channel, deliveryTag);
				return true;
			} catch (PermanentEventProcessingException ex) {
				log.error("Permanent failure processing RabbitMQ event consumer={} type={} eventId={} ref={}; routing to DLQ: {}",
						consumerName, eventType, eventId, referenceKey, ex.getMessage());
				nackToDlq(channel, deliveryTag);
				return false;
			} catch (RuntimeException ex) {
				log.warn("Consumer attempt {}/{} failed consumer={} type={} eventId={} ref={}: {}",
						attempt, maxAttempts, consumerName, eventType, eventId, referenceKey, ex.getMessage());
				if (attempt >= maxAttempts) {
					log.error("Exhausted {} consumer attempts consumer={} type={} eventId={} ref={}; routing to DLQ",
							maxAttempts, consumerName, eventType, eventId, referenceKey, ex);
					nackToDlq(channel, deliveryTag);
					return false;
				}
				sleepRetryDelay(retryDelayMs);
			}
		}

		nackToDlq(channel, deliveryTag);
		return false;
	}

	private void sleepRetryDelay(long retryDelayMs) {
		if (retryDelayMs <= 0) {
			return;
		}
		try {
			Thread.sleep(retryDelayMs);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private void ack(Channel channel, long deliveryTag) throws IOException {
		if (channel != null) {
			channel.basicAck(deliveryTag, false);
		}
	}

	private void nackToDlq(Channel channel, long deliveryTag) throws IOException {
		if (channel != null) {
			channel.basicNack(deliveryTag, false, false);
		}
	}

	public static String resolveEventId(String primary, String secondary) {
		if (!isBlank(primary)) {
			return primary.trim();
		}
		if (!isBlank(secondary)) {
			return secondary.trim();
		}
		return UUID.randomUUID().toString();
	}

	public static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
