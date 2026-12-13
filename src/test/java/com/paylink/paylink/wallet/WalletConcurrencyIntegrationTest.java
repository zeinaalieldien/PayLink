package com.paylink.paylink.wallet;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.P2PTransferRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class WalletConcurrencyIntegrationTest {

	@Autowired
	private WalletService walletService;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void hundredParallelIdenticalRequestsExecuteOnlyOnceAndNeverDoubleDebit() throws Exception {
		User user = createCommittedCustomer("conc100-" + UUID.randomUUID().toString().substring(0, 8));
		try {
			walletService.topUpCustomer(
					user.getUserId(),
					new TopUpRequest(new BigDecimal("1000.00"), "CARD-INIT"),
					"init-" + user.getUserId()
			);

			int threads = 100;
			String sharedKey = "idem-100-" + user.getUserId();
			CountDownLatch startGate = new CountDownLatch(1);
			List<Future<WalletOperationResponse>> futures = new ArrayList<>();

			try (ExecutorService pool = Executors.newFixedThreadPool(32)) {
				for (int i = 0; i < threads; i++) {
					Callable<WalletOperationResponse> task = () -> {
						startGate.await();
						return walletService.holdFunds(
								user.getUserId(),
								new HoldRequest(new BigDecimal("100.00"), "BILL-100"),
								sharedKey
						);
					};
					futures.add(pool.submit(task));
				}
				startGate.countDown();

				Set<UUID> txIds = futures.stream()
						.map(f -> {
							try {
								return f.get();
							} catch (Exception ex) {
								throw new RuntimeException(ex);
							}
						})
						.map(WalletOperationResponse::transactionId)
						.collect(Collectors.toSet());

				assertThat(txIds).hasSize(1);
			}

			WalletBalanceResponse balance = walletService.getBalance(user.getUserId(), WalletType.CUSTOMER);
			assertThat(balance.availableBalance()).isEqualByComparingTo("900.00");
			assertThat(balance.heldBalance()).isEqualByComparingTo("100.00");
			assertThat(balance.totalBalance()).isEqualByComparingTo("1000.00");

			Integer holdLedgerRows = jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM ledger_entries WHERE wallet_id = ? AND reference_id = 'BILL-100'",
					Integer.class,
					balance.walletId().toString()
			);
			assertThat(holdLedgerRows).isEqualTo(2);
		} finally {
			cleanupUser(user.getUserId());
		}
	}

	@Test
	void concurrentDebitsNeverMakeWalletNegativeAndBidirectionalP2PNeverDeadlocks() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User alice = createCommittedCustomer("concA-" + suffix);
		User bob = createCommittedCustomer("concB-" + suffix);
		try {
			walletService.topUpCustomer(alice.getUserId(),
					new TopUpRequest(new BigDecimal("250.00"), "C-A"), "topA-" + suffix);
			walletService.topUpCustomer(bob.getUserId(),
					new TopUpRequest(new BigDecimal("250.00"), "C-B"), "topB-" + suffix);

			// 1. 20 concurrent 100.00 transfers from Alice (250.00 balance) -> only 2 can succeed
			int attempts = 20;
			CountDownLatch gate1 = new CountDownLatch(1);
			List<Future<Boolean>> debitResults = new ArrayList<>();
			try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
				for (int i = 0; i < attempts; i++) {
					final int idx = i;
					debitResults.add(pool.submit(() -> {
						gate1.await();
						try {
							walletService.transferP2P(
									alice.getUserId(),
									new P2PTransferRequest(bob.getUserId(), new BigDecimal("100.00"), "P2P-" + idx),
									"p2p-over-" + suffix + "-" + idx
							);
							return true;
						} catch (InsufficientFundsException ex) {
							return false;
						}
					}));
				}
				gate1.countDown();

				long succeeded = 0;
				for (Future<Boolean> f : debitResults) {
					if (Boolean.TRUE.equals(f.get())) {
						succeeded++;
					}
				}
				assertThat(succeeded).isEqualTo(2);
			}

			WalletBalanceResponse aliceAfter = walletService.getBalance(alice.getUserId(), WalletType.CUSTOMER);
			WalletBalanceResponse bobAfter = walletService.getBalance(bob.getUserId(), WalletType.CUSTOMER);
			assertThat(aliceAfter.availableBalance()).isEqualByComparingTo("50.00");
			assertThat(bobAfter.availableBalance()).isEqualByComparingTo("450.00");

			// 2. Bidirectional concurrent transfers A <-> B (10 each of 5.00) -> zero deadlocks, sum conserved
			CountDownLatch gate2 = new CountDownLatch(1);
			List<Future<WalletOperationResponse>> p2pFutures = new ArrayList<>();
			try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
				for (int i = 0; i < 10; i++) {
					final int idx = i;
					p2pFutures.add(pool.submit(() -> {
						gate2.await();
						return walletService.transferP2P(
								alice.getUserId(),
								new P2PTransferRequest(bob.getUserId(), new BigDecimal("5.00"), "AB-" + idx),
								"ab-" + suffix + "-" + idx
						);
					}));
					p2pFutures.add(pool.submit(() -> {
						gate2.await();
						return walletService.transferP2P(
								bob.getUserId(),
								new P2PTransferRequest(alice.getUserId(), new BigDecimal("5.00"), "BA-" + idx),
								"ba-" + suffix + "-" + idx
						);
					}));
				}
				gate2.countDown();
				for (Future<WalletOperationResponse> f : p2pFutures) {
					assertThat(f.get().transactionId()).isNotNull();
				}
			}

			BigDecimal combined = walletService.getBalance(alice.getUserId(), WalletType.CUSTOMER).totalBalance()
					.add(walletService.getBalance(bob.getUserId(), WalletType.CUSTOMER).totalBalance());
			assertThat(combined).isEqualByComparingTo("500.00");
		} finally {
			cleanupUser(alice.getUserId());
			cleanupUser(bob.getUserId());
		}
	}

	private User createCommittedCustomer(String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("018" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash(passwordEncoder.encode("secret123"));
		u.setRole(Role.CUSTOMER);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(VerificationLevel.VERIFIED);
		return userRepository.saveAndFlush(u);
	}

	private void cleanupUser(UUID userId) {
		String uid = userId.toString();
		jdbcTemplate.update("DELETE FROM idempotency_records WHERE actor_user_id = ?", uid);
		jdbcTemplate.update("DELETE FROM audit_logs WHERE actor_user_id = ? OR entity_id = ?", uid, uid);
		List<String> walletIds = jdbcTemplate.queryForList(
				"SELECT wallet_id FROM wallets WHERE user_id = ?", String.class, uid
		);
		// Note: ledger_entries are immutable by DB trigger, so test rows remain isolated by unique UUIDs.
		if (walletIds.isEmpty()) {
			userRepository.deleteById(userId);
		}
	}
}
