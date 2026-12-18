package com.paylink.paylink.notifications.channel;

/**
 * Channel-specific gateway contract for Email delivery.
 */
public interface EmailProvider {

	ProviderDeliveryOutcome sendEmail(String emailAddress, String subject, String body, String paymentReference);
}
