package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import org.springframework.stereotype.Component;

/**
 * Adapter translating NotificationChannelRequest to PushProvider calls.
 */
@Component
public class PushNotificationAdapter implements NotificationChannelAdapter {

	private final PushProvider pushProvider;

	public PushNotificationAdapter(PushProvider pushProvider) {
		this.pushProvider = pushProvider;
	}

	@Override
	public NotificationChannel channel() {
		return NotificationChannel.PUSH;
	}

	@Override
	public ProviderDeliveryOutcome deliver(NotificationChannelRequest request) {
		return pushProvider.sendPush(
				request.customerId(),
				request.recipient(),
				request.subject(),
				request.body(),
				request.paymentReference()
		);
	}
}
