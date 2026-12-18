package com.paylink.paylink.notifications.channel;

/**
 * Result returned by a channel provider (SMS, Email, or Push), distinguishing
 * transient retryable failures from permanent invalid-request failures.
 */
public record ProviderDeliveryOutcome(
		boolean delivered,
		boolean permanentFailure,
		String providerMessageId,
		String errorMessage
) {
	public ProviderDeliveryOutcome(boolean delivered, String providerMessageId, String errorMessage) {
		this(delivered, false, providerMessageId, errorMessage);
	}

	public static ProviderDeliveryOutcome success(String providerMessageId) {
		return new ProviderDeliveryOutcome(true, false, providerMessageId, null);
	}

	public static ProviderDeliveryOutcome failure(String errorMessage) {
		return new ProviderDeliveryOutcome(false, false, null, errorMessage);
	}

	public static ProviderDeliveryOutcome permanentFailure(String errorMessage) {
		return new ProviderDeliveryOutcome(false, true, null, errorMessage);
	}
}
