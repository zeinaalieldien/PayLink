package com.paylink.paylink.ledger.repository;

import com.paylink.paylink.ledger.entity.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

	List<LedgerEntry> findByWallet_WalletIdOrderByCreatedAtDesc(UUID walletId);

	List<LedgerEntry> findByJournalId(UUID journalId);

	List<LedgerEntry> findByReferenceIdOrderByCreatedAtAsc(String referenceId);
}
