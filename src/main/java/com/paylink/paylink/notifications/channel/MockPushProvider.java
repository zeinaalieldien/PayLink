package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.notifications.config.NotificationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Safe mock Push notification provider for local development and university demonstrations.
 */
@Component
public class MockPushProvider implements PushProvider {

	private static final Logger log = LoggerFactory.getLogger(MockPushProvider.class);

	public record SentPushRecord(
			String messageId,
			UUID customerId,
			String target,
			String title,
			String body,
			String paymentReference,
			Instant sentAt
	) {
	}

	private final NotificationProperties properties;
	private final List<SentPushRecord> sentMessages = new CopyOnWriteArrayList<>();

	public MockPushProvider(NotificationProperties properties) {
		this.properties = properties;
	}

	@Override
	public ProviderDeliveryOutcome sendPush(
			UUID customerId,
			String target,
			String title,
			String body,
			String paymentReference
	) {
		if (customerId == null && (target == null || target.isBlank())) {
			return ProviderDeliveryOutcome.permanentFailure("Missing customer push target");
		}
		String permanentMarker = properties.getMock().getPermanentFailureMarker();
		if (permanentMarker != null && !permanentMarker.isBlank() && target != null && target.contains(permanentMarker)) {
			log.warn("[MOCK-PUSH] Permanent invalid push target for ref={}, target={}", paymentReference, target);
			return ProviderDeliveryOutcome.permanentFailure("Invalid push registration token");
		}
		String marker = properties.getMock().getFailureMarker();
		if (marker != null && !marker.isBlank() && target != null && target.contains(marker)) {
			log.warn("[MOCK-PUSH] Simulated push delivery failure for ref={}, target={}", paymentReference, target);
			return ProviderDeliveryOutcome.failure("Simulated mock push gateway failure");
		}
		String messageId = "MOCK-PUSH-" + UUID.randomUUID().toString().substring(0, 8);
		sentMessages.add(new SentPushRecord(messageId, customerId, target, title, body, paymentReference, Instant.now()));
		log.info("[MOCK-PUSH] Dispatched messageId={}, ref={}, customerId={}, title={}",
				messageId, paymentReference, customerId, title);
		return ProviderDeliveryOutcome.success(messageId);
	}

	public List<SentPushRecord> getSentMessages() {
		return List.copyOf(sentMessages);
	}

	public void clearSentMessages() {
		sentMessages.clear();
	}
}
