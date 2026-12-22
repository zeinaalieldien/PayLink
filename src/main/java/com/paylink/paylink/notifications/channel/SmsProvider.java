package com.paylink.paylink.notifications.channel;

/**
 * Channel-specific gateway contract for SMS delivery.
 */
public interface SmsProvider {

	ProviderDeliveryOutcome sendSms(String phoneNumber, String message, String paymentReference);
}
