package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import org.springframework.stereotype.Component;

/**
 * Adapter translating NotificationChannelRequest to SmsProvider calls.
 */
@Component
public class SmsNotificationAdapter implements NotificationChannelAdapter {

	private final SmsProvider smsProvider;

	public SmsNotificationAdapter(SmsProvider smsProvider) {
		this.smsProvider = smsProvider;
	}

	@Override
	public NotificationChannel channel() {
		return NotificationChannel.SMS;
	}

	@Override
	public ProviderDeliveryOutcome deliver(NotificationChannelRequest request) {
		return smsProvider.sendSms(request.recipient(), request.body(), request.paymentReference());
	}
}
