package com.paylink.paylink.events.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Records broker event IDs already processed by each consumer to guarantee idempotent handling.
 */
@Entity
@Table(name = "processed_broker_events")
@IdClass(ProcessedBrokerEventId.class)
public class ProcessedBrokerEvent {

	@Id
	@Column(name = "consumer_name", nullable = false, length = 60)
	private String consumerName;

	@Id
	@Column(name = "event_id", nullable = false, length = 100)
	private String eventId;

	@Column(name = "event_type", nullable = false, length = 100)
	private String eventType;

	@Column(name = "reference_key", length = 120)
	private String referenceKey;

	@Column(name = "processed_at", nullable = false, updatable = false)
	private Instant processedAt;

	@PrePersist
	void prePersist() {
		if (processedAt == null) {
			processedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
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

	public String getEventType() {
		return eventType;
	}

	public void setEventType(String eventType) {
		this.eventType = eventType;
	}

	public String getReferenceKey() {
		return referenceKey;
	}

	public void setReferenceKey(String referenceKey) {
		this.referenceKey = referenceKey;
	}

	public Instant getProcessedAt() {
		return processedAt;
	}

	public void setProcessedAt(Instant processedAt) {
		this.processedAt = processedAt;
	}
}
