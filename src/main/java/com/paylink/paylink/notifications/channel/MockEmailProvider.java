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
 * Safe mock Email provider for local development and university demonstrations.
 */
@Component
public class MockEmailProvider implements EmailProvider {

	private static final Logger log = LoggerFactory.getLogger(MockEmailProvider.class);

	public record SentEmailRecord(
			String messageId,
			String emailAddress,
			String subject,
			String body,
			String paymentReference,
			Instant sentAt
	) {
	}

	private final NotificationProperties properties;
	private final List<SentEmailRecord> sentMessages = new CopyOnWriteArrayList<>();

	public MockEmailProvider(NotificationProperties properties) {
		this.properties = properties;
	}

	@Override
	public ProviderDeliveryOutcome sendEmail(String emailAddress, String subject, String body, String paymentReference) {
		if (emailAddress == null || emailAddress.isBlank() || !emailAddress.contains("@")) {
			return ProviderDeliveryOutcome.permanentFailure("Invalid or missing customer email address for EMAIL");
		}
		String permanentMarker = properties.getMock().getPermanentFailureMarker();
		if (permanentMarker != null && !permanentMarker.isBlank() && emailAddress.contains(permanentMarker)) {
			log.warn("[MOCK-EMAIL] Permanent invalid recipient for ref={}, recipient={}", paymentReference, emailAddress);
			return ProviderDeliveryOutcome.permanentFailure("Invalid email address");
		}
		String marker = properties.getMock().getFailureMarker();
		if (marker != null && !marker.isBlank() && emailAddress.contains(marker)) {
			log.warn("[MOCK-EMAIL] Simulated email delivery failure for ref={}, recipient={}", paymentReference, emailAddress);
			return ProviderDeliveryOutcome.failure("Simulated mock SMTP gateway failure");
		}
		String messageId = "MOCK-EMAIL-" + UUID.randomUUID().toString().substring(0, 8);
		sentMessages.add(new SentEmailRecord(messageId, emailAddress, subject, body, paymentReference, Instant.now()));
		log.info("[MOCK-EMAIL] Dispatched messageId={}, ref={}, to={}, subject={}", messageId, paymentReference, emailAddress, subject);
		return ProviderDeliveryOutcome.success(messageId);
	}

	public List<SentEmailRecord> getSentMessages() {
		return List.copyOf(sentMessages);
	}

	public void clearSentMessages() {
		sentMessages.clear();
	}
}
