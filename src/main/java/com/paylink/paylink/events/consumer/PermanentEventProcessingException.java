package com.paylink.paylink.events.consumer;

/**
 * Thrown when a consumed broker message is permanently invalid (missing identifiers or malformed data)
 * and should be routed straight to the Dead-Letter Queue without local retries.
 */
public class PermanentEventProcessingException extends RuntimeException {

	public PermanentEventProcessingException(String message) {
		super(message);
	}
}
