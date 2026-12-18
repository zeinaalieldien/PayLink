package com.paylink.paylink.events.idempotency;

import java.io.Serializable;
import java.util.Objects;

/**
 * Composite primary key (consumerName, eventId) for broker message deduplication.
 */
public class ProcessedBrokerEventId implements Serializable {

	private String consumerName;
	private String eventId;

	public ProcessedBrokerEventId() {
	}

	public ProcessedBrokerEventId(String consumerName, String eventId) {
		this.consumerName = consumerName;
		this.eventId = eventId;
	}

	public String getConsumerName() {
		return consumerName;
	}

	public void setConsumerName(String consumerName) {
		this.consumerName = consumerName;
	}

	public String getEventId() {
		return eventId;
	}

	public void setEventId(String eventId) {
		this.eventId = eventId;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ProcessedBrokerEventId that)) {
			return false;
		}
		return Objects.equals(consumerName, that.consumerName) && Objects.equals(eventId, that.eventId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(consumerName, eventId);
	}
}
