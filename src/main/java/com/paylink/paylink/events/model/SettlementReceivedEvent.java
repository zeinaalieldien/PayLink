package com.paylink.paylink.events.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Integration event published when a biller settlement CSV file is uploaded and validated (FR-23).
 */
public record SettlementReceivedEvent(
		String eventId,
		UUID fileId,
		UUID billerId,
		String billerCode,
		String fileName,
		String fileHash,
		LocalDate settlementDate,
		int totalRecords,
		int validRecords,
		int invalidRecords,
		int duplicateRecords,
		UUID triggeredBy,
		Instant occurredAt
) {
}
