package com.paylink.paylink.ledger.service;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.ledger.entity.LedgerDirection;
import com.paylink.paylink.ledger.entity.LedgerEntry;
import com.paylink.paylink.ledger.entity.LedgerEntryType;
import com.paylink.paylink.ledger.repository.LedgerEntryRepository;
import com.paylink.paylink.wallet.entity.Wallet;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Records balanced double-entry ledger pairs for every wallet balance mutation (FR-5, NFR-1).
 */
@Service
public class LedgerService {

	private final LedgerEntryRepository ledgerEntryRepository;

	public LedgerService(LedgerEntryRepository ledgerEntryRepository) {
		this.ledgerEntryRepository = ledgerEntryRepository;
	}

	public UUID recordDoubleEntry(
			Wallet debitWallet,
			LedgerEntryType debitType,
			Wallet creditWallet,
			LedgerEntryType creditType,
			BigDecimal amount,
			UUID walletTransactionId,
			String referenceId
	) {
		if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Ledger amount must be positive");
		}
		UUID journalId = UUID.randomUUID();

		LedgerEntry debit = buildEntry(
				journalId, debitWallet, walletTransactionId, referenceId,
				LedgerDirection.DEBIT, debitType, amount
		);
		LedgerEntry credit = buildEntry(
				journalId, creditWallet, walletTransactionId, referenceId,
				LedgerDirection.CREDIT, creditType, amount
		);

		ledgerEntryRepository.saveAll(List.of(debit, credit));
		return journalId;
	}

	private LedgerEntry buildEntry(
			UUID journalId,
			Wallet wallet,
			UUID walletTransactionId,
			String referenceId,
			LedgerDirection direction,
			LedgerEntryType entryType,
			BigDecimal amount
	) {
		LedgerEntry entry = new LedgerEntry();
		entry.setJournalId(journalId);
		entry.setWallet(wallet);
		entry.setWalletTransactionId(walletTransactionId);
		entry.setReferenceId(referenceId);
		entry.setDirection(direction);
		entry.setEntryType(entryType);
		entry.setAmount(amount);
		entry.setAvailableAfter(wallet.getAvailableBalance());
		entry.setHeldAfter(wallet.getHeldBalance());
		return entry;
	}
}
