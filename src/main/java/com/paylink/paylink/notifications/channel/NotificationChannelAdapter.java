package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.notifications.entity.NotificationChannel;

/**
 * Port/Adapter interface isolating notification channel delivery details from core notification orchestration.
 */
public interface NotificationChannelAdapter {

	NotificationChannel channel();

	ProviderDeliveryOutcome deliver(NotificationChannelRequest request);
}
