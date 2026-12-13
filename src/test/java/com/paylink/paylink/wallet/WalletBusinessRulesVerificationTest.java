package com.paylink.paylink.wallet;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.AgentProfile;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.AgentProfileRepository;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.ledger.entity.LedgerDirection;
import com.paylink.paylink.ledger.entity.LedgerEntry;
import com.paylink.paylink.ledger.repository.LedgerEntryRepository;
import com.paylink.paylink.pricing.dto.PricingDtos.AgentCommissionResponse;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.entity.SettlementStatus;
import com.paylink.paylink.pricing.service.CommissionService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldResolutionRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.SupportRefundRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.Wallet;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.repository.WalletRepository;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class WalletBusinessRulesVerificationTest {

	@Autowired
	private WalletService walletService;
	@Autowired
	private CommissionService commissionService;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private AgentProfileRepository agentProfileRepository;
	@Autowired
	private WalletRepository walletRepository;
	@Autowired
	private LedgerEntryRepository ledgerEntryRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	@Transactional
	void ledgerIntegrityEveryJournalBalancedAndLatestEntryMatchesWalletBalances() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "li-c-" + suffix);
		User agent = createAgent("li-a-" + suffix, new BigDecimal("50000.00"));

		// Top-up
		WalletOperationResponse topUp = walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("500.00"), "CARD-LI"),
				"li-topup-" + suffix
		);
		UUID customerWalletId = topUp.targetWalletId();

		// Hold + Release
		String relRef = "LI-REL-" + suffix;
		walletService.holdFunds(customer.getUserId(), new HoldRequest(new BigDecimal("100.00"), relRef), "li-hold1-" + suffix);
		walletService.releaseHold(
				customer.getUserId(),
				new HoldResolutionRequest(customerWalletId, new BigDecimal("100.00"), relRef, "Failed biller"),
				"li-rel1-" + suffix
		);

		// Hold + Settle with fee
		String settleRef = "LI-ELEC-" + suffix;
		walletService.holdFunds(customer.getUserId(), new HoldRequest(new BigDecimal("202.50"), settleRef), "li-hold2-" + suffix);
		walletService.settleHoldWithFee(
				customer.getUserId(),
				customerWalletId,
				new BigDecimal("200.00"),
				new BigDecimal("2.50"),
				settleRef,
				"li-settle-" + suffix
		);

		// Agent commission
		commissionService.processCommission(
				agent.getUserId(),
				settleRef,
				ServiceCategory.ELECTRICITY,
				new BigDecimal("2.50"),
				SettlementStatus.SUCCEEDED,
				"li-comm-" + suffix
		);

		// Verify every journal_id has SUM(DEBIT) == SUM(CREDIT)
		List<LedgerEntry> allEntries = ledgerEntryRepository.findAll();
		assertThat(allEntries).isNotEmpty();

		Map<UUID, List<LedgerEntry>> byJournal = allEntries.stream()
				.collect(Collectors.groupingBy(LedgerEntry::getJournalId));
		for (Map.Entry<UUID, List<LedgerEntry>> journal : byJournal.entrySet()) {
			BigDecimal debits = journal.getValue().stream()
					.filter(e -> e.getDirection() == LedgerDirection.DEBIT)
					.map(LedgerEntry::getAmount)
					.reduce(BigDecimal.ZERO, BigDecimal::add);
			BigDecimal credits = journal.getValue().stream()
					.filter(e -> e.getDirection() == LedgerDirection.CREDIT)
					.map(LedgerEntry::getAmount)
					.reduce(BigDecimal.ZERO, BigDecimal::add);
			assertThat(debits)
					.as("Journal %s must be balanced (DEBIT == CREDIT)", journal.getKey())
					.isEqualByComparingTo(credits);
		}

		// Verify for every wallet used, latest ledger entry's available_after and held_after equal wallet balances
		Set<UUID> usedWalletIds = new HashSet<>();
		usedWalletIds.add(customerWalletId);
		usedWalletIds.add(walletService.getBalance(agent.getUserId(), WalletType.AGENT_FLOAT).walletId());
		usedWalletIds.add(systemWallet(WalletType.SYS_TOPUP_CLEARING).getWalletId());
		usedWalletIds.add(systemWallet(WalletType.SYS_BILLER_SETTLEMENT).getWalletId());
		usedWalletIds.add(systemWallet(WalletType.SYS_FEE_REVENUE).getWalletId());
		usedWalletIds.add(systemWallet(WalletType.SYS_COMMISSION_EXPENSE).getWalletId());

		for (UUID walletId : usedWalletIds) {
			Wallet wallet = walletRepository.findById(walletId).orElseThrow();
			List<LedgerEntry> entries = ledgerEntryRepository.findByWallet_WalletIdOrderByCreatedAtDesc(walletId);
			assertThat(entries).as("Wallet %s should have ledger entries", walletId).isNotEmpty();
			Instant maxCreatedAt = entries.stream()
					.map(LedgerEntry::getCreatedAt)
					.max(Instant::compareTo)
					.orElseThrow();
			List<LedgerEntry> latestEntries = entries.stream()
					.filter(e -> e.getCreatedAt().equals(maxCreatedAt))
					.toList();
			assertThat(latestEntries)
					.as("Latest timestamp entries for wallet %s should contain matching available_after=%s and held_after=%s",
							wallet.getOwnerKey(), wallet.getAvailableBalance(), wallet.getHeldBalance())
					.anyMatch(e -> e.getAvailableAfter().compareTo(wallet.getAvailableBalance()) == 0
							&& e.getHeldAfter().compareTo(wallet.getHeldBalance()) == 0);
		}
	}

	@Test
	void concurrentDoubleHoldOn100BalanceAllowsOnlyOneAndThrowsInsufficientFundsForOther() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "conc-h-" + suffix);
		try {
			walletService.topUpCustomer(
					customer.getUserId(),
					new TopUpRequest(new BigDecimal("100.00"), "CARD-CONC"),
					"conc-topup-" + suffix
			);

			CountDownLatch startGate = new CountDownLatch(1);
			List<Future<WalletOperationResponse>> futures = new ArrayList<>();

			try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
				for (int i = 0; i < 2; i++) {
					final int idx = i;
					Callable<WalletOperationResponse> task = () -> {
						startGate.await();
						return walletService.holdFunds(
								customer.getUserId(),
								new HoldRequest(new BigDecimal("100.00"), "CONC-HOLD-" + idx + "-" + suffix),
								"conc-hold-key-" + idx + "-" + suffix
						);
					};
					futures.add(pool.submit(task));
				}
				startGate.countDown();

				int successes = 0;
				int insufficientFundsFailures = 0;
				for (Future<WalletOperationResponse> future : futures) {
					try {
						WalletOperationResponse response = future.get();
						assertThat(response.transactionId()).isNotNull();
						successes++;
					} catch (ExecutionException ex) {
						assertThat(ex.getCause()).isInstanceOf(InsufficientFundsException.class);
						insufficientFundsFailures++;
					}
				}

				assertThat(successes).isEqualTo(1);
				assertThat(insufficientFundsFailures).isEqualTo(1);
			}

			WalletBalanceResponse balance = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
			assertThat(balance.availableBalance()).isEqualByComparingTo("0.00");
			assertThat(balance.heldBalance()).isEqualByComparingTo("100.00");
			assertThat(balance.availableBalance()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
			assertThat(balance.heldBalance()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
		} finally {
			cleanupCommittedUser(customer.getUserId());
		}
	}

	@Test
	@Transactional
	void fullPaymentFlowElectricity350With250FeeAnd100AgentCommission() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "fp-c-" + suffix);
		User agent = createAgent("fp-a-" + suffix, new BigDecimal("50000.00"));

		BigDecimal settlementBefore = systemWallet(WalletType.SYS_BILLER_SETTLEMENT).getAvailableBalance();
		BigDecimal feeRevenueBefore = systemWallet(WalletType.SYS_FEE_REVENUE).getAvailableBalance();

		walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("500.00"), "CARD-FP"),
				"fp-topup-" + suffix
		);

		String billRef = "ELEC-350-" + suffix;
		WalletOperationResponse hold = walletService.holdFunds(
				customer.getUserId(),
				new HoldRequest(new BigDecimal("352.50"), billRef),
				"fp-hold-" + suffix
		);

		walletService.settleHoldWithFee(
				customer.getUserId(),
				hold.sourceWalletId(),
				new BigDecimal("350.00"),
				new BigDecimal("2.50"),
				billRef,
				"fp-settle-" + suffix
		);

		AgentCommissionResponse commission = commissionService.processCommission(
				agent.getUserId(),
				billRef,
				ServiceCategory.ELECTRICITY,
				new BigDecimal("2.50"),
				SettlementStatus.SUCCEEDED,
				"fp-comm-" + suffix
		);
		assertThat(commission.commissionAmount()).isEqualByComparingTo("1.00");

		WalletBalanceResponse customerBal = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(customerBal.availableBalance()).isEqualByComparingTo("147.50");
		assertThat(customerBal.heldBalance()).isEqualByComparingTo("0.00");

		Wallet settlementAfter = systemWallet(WalletType.SYS_BILLER_SETTLEMENT);
		assertThat(settlementAfter.getAvailableBalance())
				.isEqualByComparingTo(settlementBefore.add(new BigDecimal("350.00")));

		Wallet feeRevenueAfter = systemWallet(WalletType.SYS_FEE_REVENUE);
		assertThat(feeRevenueAfter.getAvailableBalance())
				.isEqualByComparingTo(feeRevenueBefore.add(new BigDecimal("2.50")));

		WalletBalanceResponse agentBal = walletService.getBalance(agent.getUserId(), WalletType.AGENT_FLOAT);
		assertThat(agentBal.availableBalance()).isEqualByComparingTo("1.00");
	}

	@Test
	@Transactional
	void failedPaymentFlowHold100ThenReleaseRestoresAvailableZerosHeldAndKeepsDailyUsedNonNegative() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "fail-c-" + suffix);

		WalletOperationResponse topUp = walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("250.00"), "CARD-FAIL"),
				"fail-topup-" + suffix
		);
		BigDecimal originalAvailable = topUp.availableBalanceAfter();
		assertThat(originalAvailable).isEqualByComparingTo("250.00");

		String ref = "FAIL-PAY-" + suffix;
		WalletOperationResponse hold = walletService.holdFunds(
				customer.getUserId(),
				new HoldRequest(new BigDecimal("100.00"), ref),
				"fail-hold-" + suffix
		);
		assertThat(hold.availableBalanceAfter()).isEqualByComparingTo("150.00");
		assertThat(hold.heldBalanceAfter()).isEqualByComparingTo("100.00");

		WalletOperationResponse release = walletService.releaseHold(
				customer.getUserId(),
				new HoldResolutionRequest(hold.sourceWalletId(), new BigDecimal("100.00"), ref, "Biller failed"),
				"fail-rel-" + suffix
		);
		assertThat(release.availableBalanceAfter()).isEqualByComparingTo(originalAvailable);
		assertThat(release.heldBalanceAfter()).isEqualByComparingTo("0.00");

		User reloaded = userRepository.findById(customer.getUserId()).orElseThrow();
		assertThat(reloaded.getDailyUsedAmount()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
	}

	@Test
	@Transactional
	void refundCannotBeDoneTwiceAndCannotExceedPaidAmount() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "ref-c-" + suffix);
		User support = createUser(Role.SUPPORT, VerificationLevel.VERIFIED, "ref-s-" + suffix);

		WalletOperationResponse topUp = walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("200.00"), "CARD-REF"),
				"ref-topup-" + suffix
		);

		String ref = "PAID-BILL-" + suffix;
		walletService.holdFunds(
				customer.getUserId(),
				new HoldRequest(new BigDecimal("100.00"), ref),
				"ref-hold-" + suffix
		);
		walletService.settleHold(
				customer.getUserId(),
				new HoldResolutionRequest(topUp.targetWalletId(), new BigDecimal("100.00"), ref, "Settled"),
				"ref-settle-" + suffix
		);

		// First full refund succeeds
		WalletOperationResponse firstRefund = walletService.refundSettled(
				support.getUserId(),
				new SupportRefundRequest(customer.getUserId(), new BigDecimal("100.00"), ref, "Duplicate charge"),
				"ref-key-1-" + suffix
		);
		assertThat(firstRefund.availableBalanceAfter()).isEqualByComparingTo("200.00");

		// Second refund with a different idempotency key must fail
		assertThatThrownBy(() -> walletService.refundSettled(
				support.getUserId(),
				new SupportRefundRequest(customer.getUserId(), new BigDecimal("100.00"), ref, "Second refund"),
				"ref-key-2-" + suffix
		)).isInstanceOf(InvalidOperationException.class);

		// Partial refund exceeding paid amount on a fresh settled bill must also fail
		String ref2 = "PAID-BILL-2-" + suffix;
		walletService.holdFunds(
				customer.getUserId(),
				new HoldRequest(new BigDecimal("80.00"), ref2),
				"ref2-hold-" + suffix
		);
		walletService.settleHold(
				customer.getUserId(),
				new HoldResolutionRequest(topUp.targetWalletId(), new BigDecimal("80.00"), ref2, "Settled"),
				"ref2-settle-" + suffix
		);

		assertThatThrownBy(() -> walletService.refundSettled(
				support.getUserId(),
				new SupportRefundRequest(customer.getUserId(), new BigDecimal("80.01"), ref2, "Over refund"),
				"ref2-key-over-" + suffix
		)).isInstanceOf(InvalidOperationException.class);
	}

	private Wallet systemWallet(WalletType type) {
		return walletRepository.findByOwnerKey(Wallet.ownerKeyForSystem(type)).orElseThrow();
	}

	private User createUser(Role role, VerificationLevel level, String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("016" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash(passwordEncoder.encode("secret123"));
		u.setRole(role);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(level);
		return userRepository.saveAndFlush(u);
	}

	private User createAgent(String prefix, BigDecimal dailyLimit) {
		User agent = createUser(Role.AGENT, VerificationLevel.VERIFIED, prefix);
		AgentProfile profile = new AgentProfile();
		profile.setAgent(agent);
		profile.setDailyLimit(dailyLimit);
		profile.setDailyUsedAmount(BigDecimal.ZERO);
		profile.setUsageDate(LocalDate.now(ZoneId.of("Africa/Cairo")));
		agentProfileRepository.saveAndFlush(profile);
		return agent;
	}

	private void cleanupCommittedUser(UUID userId) {
		String uid = userId.toString();
		jdbcTemplate.update("DELETE FROM idempotency_records WHERE actor_user_id = ?", uid);
		jdbcTemplate.update("DELETE FROM audit_logs WHERE actor_user_id = ? OR entity_id = ?", uid, uid);
		List<String> walletIds = jdbcTemplate.queryForList(
				"SELECT wallet_id FROM wallets WHERE user_id = ?", String.class, uid
		);
		if (walletIds.isEmpty()) {
			userRepository.deleteById(userId);
		}
	}
}
