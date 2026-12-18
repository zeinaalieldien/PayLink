package com.paylink.paylink.events.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedBrokerEventRepository extends JpaRepository<ProcessedBrokerEvent, ProcessedBrokerEventId> {

	boolean existsByConsumerNameAndEventId(String consumerName, String eventId);
}
