package com.paylink.paylink.ledger;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.ledger.entity.LedgerEntry;
import com.paylink.paylink.ledger.repository.LedgerEntryRepository;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.service.WalletService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class LedgerImmutabilityIntegrationTest {

	@Autowired
	private WalletService walletService;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private LedgerEntryRepository ledgerEntryRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private EntityManager entityManager;

	@Test
	void ledgerEntriesCannotBeUpdatedOrDeletedViaJpa() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = new User();
		customer.setFullName("Immutable Ledger Test");
		customer.setEmail("ledger-" + suffix + "@paylink.eg");
		customer.setPhoneNumber("019" + suffix);
		customer.setPasswordHash(passwordEncoder.encode("secret123"));
		customer.setRole(Role.CUSTOMER);
		customer.setStatus(AccountStatus.ACTIVE);
		customer.setVerificationLevel(VerificationLevel.BASIC);
		customer = userRepository.saveAndFlush(customer);

		WalletOperationResponse topUp = walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("100.00"), "IMMUTABLE-CARD"),
				"imm-" + suffix
		);

		List<LedgerEntry> entries = ledgerEntryRepository.findByWallet_WalletIdOrderByCreatedAtDesc(
				topUp.targetWalletId()
		);
		assertThat(entries).hasSize(1);
		LedgerEntry entry = entries.getFirst();
		UUID entryId = entry.getEntryId();

		// 1. Hibernate @Immutable + updatable=false ignores/prevents UPDATE in DB
		entry.setAmount(new BigDecimal("9999.00"));
		ledgerEntryRepository.saveAndFlush(entry);
		entityManager.clear();

		LedgerEntry reloaded = ledgerEntryRepository.findById(entryId).orElseThrow();
		assertThat(reloaded.getAmount()).isEqualByComparingTo("100.00");

		// 2. @PreRemove blocks entity deletion
		assertThatThrownBy(() -> {
			entityManager.remove(reloaded);
			entityManager.flush();
		}).isInstanceOf(IllegalStateException.class);
	}
}
