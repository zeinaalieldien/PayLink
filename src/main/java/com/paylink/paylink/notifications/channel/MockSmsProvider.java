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
 * Safe mock SMS provider for local development and university demonstrations.
 */
@Component
public class MockSmsProvider implements SmsProvider {

	private static final Logger log = LoggerFactory.getLogger(MockSmsProvider.class);

	public record SentSmsRecord(String messageId, String phoneNumber, String message, String paymentReference, Instant sentAt) {
	}

	private final NotificationProperties properties;
	private final List<SentSmsRecord> sentMessages = new CopyOnWriteArrayList<>();

	public MockSmsProvider(NotificationProperties properties) {
		this.properties = properties;
	}

	@Override
	public ProviderDeliveryOutcome sendSms(String phoneNumber, String message, String paymentReference) {
		if (phoneNumber == null || phoneNumber.isBlank()) {
			return ProviderDeliveryOutcome.permanentFailure("Missing customer phone number for SMS");
		}
		String permanentMarker = properties.getMock().getPermanentFailureMarker();
		if (permanentMarker != null && !permanentMarker.isBlank() && phoneNumber.contains(permanentMarker)) {
			log.warn("[MOCK-SMS] Permanent invalid recipient for ref={}, recipient={}", paymentReference, phoneNumber);
			return ProviderDeliveryOutcome.permanentFailure("Invalid SMS phone number");
		}
		String marker = properties.getMock().getFailureMarker();
		if (marker != null && !marker.isBlank() && phoneNumber.contains(marker)) {
			log.warn("[MOCK-SMS] Simulated SMS delivery failure for ref={}, recipient={}", paymentReference, phoneNumber);
			return ProviderDeliveryOutcome.failure("Simulated mock SMS gateway failure");
		}
		String messageId = "MOCK-SMS-" + UUID.randomUUID().toString().substring(0, 8);
		sentMessages.add(new SentSmsRecord(messageId, phoneNumber, message, paymentReference, Instant.now()));
		log.info("[MOCK-SMS] Dispatched messageId={}, ref={}, to={}, body={}", messageId, paymentReference, phoneNumber, message);
		return ProviderDeliveryOutcome.success(messageId);
	}

	public List<SentSmsRecord> getSentMessages() {
		return List.copyOf(sentMessages);
	}

	public void clearSentMessages() {
		sentMessages.clear();
	}
}
