package com.paylink.paylink.notifications.channel;

import java.util.UUID;

/**
 * Channel-specific gateway contract for Push notification delivery.
 */
public interface PushProvider {

	ProviderDeliveryOutcome sendPush(UUID customerId, String target, String title, String body, String paymentReference);
}
