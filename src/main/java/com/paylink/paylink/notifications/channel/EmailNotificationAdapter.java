package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import org.springframework.stereotype.Component;

/**
 * Adapter translating NotificationChannelRequest to EmailProvider calls.
 */
@Component
public class EmailNotificationAdapter implements NotificationChannelAdapter {

	private final EmailProvider emailProvider;

	public EmailNotificationAdapter(EmailProvider emailProvider) {
		this.emailProvider = emailProvider;
	}

	@Override
	public NotificationChannel channel() {
		return NotificationChannel.EMAIL;
	}

	@Override
	public ProviderDeliveryOutcome deliver(NotificationChannelRequest request) {
		return emailProvider.sendEmail(request.recipient(), request.subject(), request.body(), request.paymentReference());
	}
}
