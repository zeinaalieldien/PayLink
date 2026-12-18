package com.paylink.paylink.ledger.entity;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerEntryTest {

	@Test
	void prePersistTruncatesCreatedAtToMicrosecondPrecision() {
		LedgerEntry entry = new LedgerEntry();
		entry.prePersist();

		Instant createdAt = entry.getCreatedAt();
		assertThat(createdAt).isNotNull();
		assertThat(createdAt.getNano() % 1_000).isZero();
	}
}
