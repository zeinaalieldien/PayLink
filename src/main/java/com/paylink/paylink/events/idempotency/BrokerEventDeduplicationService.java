package com.paylink.paylink.events.idempotency;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provides atomic duplicate-event detection per consumer and event ID.
 */
@Service
public class BrokerEventDeduplicationService {

	private final ProcessedBrokerEventRepository repository;

	public BrokerEventDeduplicationService(ProcessedBrokerEventRepository repository) {
		this.repository = repository;
	}

	@Transactional(readOnly = true)
	public boolean isAlreadyProcessed(String consumerName, String eventId) {
		if (eventId == null || eventId.isBlank()) {
			return false;
		}
		return repository.existsByConsumerNameAndEventId(consumerName, eventId.trim());
	}

	@Transactional
	public boolean markIfFirstProcessing(String consumerName, String eventId, String eventType, String referenceKey) {
		if (eventId == null || eventId.isBlank()) {
			return true;
		}
		String trimmedId = eventId.trim();
		if (repository.existsByConsumerNameAndEventId(consumerName, trimmedId)) {
			return false;
		}
		ProcessedBrokerEvent entry = new ProcessedBrokerEvent();
		entry.setConsumerName(consumerName);
		entry.setEventId(trimmedId);
		entry.setEventType(eventType);
		entry.setReferenceKey(referenceKey);
		try {
			repository.saveAndFlush(entry);
			return true;
		} catch (DataIntegrityViolationException ex) {
			return false;
		}
	}
}
