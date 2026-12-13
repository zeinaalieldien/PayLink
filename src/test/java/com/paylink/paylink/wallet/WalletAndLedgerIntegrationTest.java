package com.paylink.paylink.wallet;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.AgentProfile;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.AgentProfileRepository;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.ledger.repository.LedgerEntryRepository;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class WalletAndLedgerIntegrationTest {

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private ObjectMapper objectMapper;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private AgentProfileRepository agentProfileRepository;
	@Autowired
	private LedgerEntryRepository ledgerEntryRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtService jwtService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUpMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.apply(springSecurity())
				.build();
	}

	@Test
	void topUpP2PAtomicRollbackHoldReleaseSettleAndSupportRefund() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User alice = createUser(Role.CUSTOMER, VerificationLevel.BASIC, "a-" + suffix);
		User bob = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "b-" + suffix);
		User support = createUser(Role.SUPPORT, VerificationLevel.VERIFIED, "s-" + suffix);
		User admin = createUser(Role.ADMIN, VerificationLevel.VERIFIED, "adm-" + suffix);

		String aliceToken = tokenFor(alice);
		String bobToken = tokenFor(bob);
		String supportToken = tokenFor(support);
		String adminToken = tokenFor(admin);

		// 1. Top up Alice 600.00 EGP + verify idempotent replay + 409 mismatch
		String topUpKey = "topup-" + suffix;
		MvcResult topUpRes = mockMvc.perform(post("/api/wallets/me/top-up")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", topUpKey)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":600.00,\"cardReference\":\"CARD-123\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(600.00))
				.andReturn();

		String firstTxId = objectMapper.readTree(topUpRes.getResponse().getContentAsString())
				.get("transactionId").asString();

		// Replay same key & payload -> same txId, balance stays 600.00
		mockMvc.perform(post("/api/wallets/me/top-up")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", topUpKey)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":600.00,\"cardReference\":\"CARD-123\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.transactionId").value(firstTxId))
				.andExpect(jsonPath("$.availableBalanceAfter").value(600.00));

		// Same key & different payload -> 409 Conflict
		mockMvc.perform(post("/api/wallets/me/top-up")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", topUpKey)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":700.00,\"cardReference\":\"CARD-123\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

		// 2. P2P transfer 200.00 from Alice to Bob
		mockMvc.perform(post("/api/wallets/transfers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", "p2p-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "recipientUserId": "%s",
								  "amount": 200.00,
								  "referenceId": "P2P-1"
								}
								""".formatted(bob.getUserId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(400.00));

		mockMvc.perform(get("/api/wallets/me")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalance").value(200.00));

		// 3. Insufficient balance failure rolls back Alice's daily limit usage too!
		BigDecimal usedBeforeFailed = userRepository.findById(alice.getUserId()).orElseThrow().getDailyUsedAmount();
		assertThat(usedBeforeFailed).isEqualByComparingTo("200.00");

		mockMvc.perform(post("/api/wallets/transfers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", "p2p-fail-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "recipientUserId": "%s",
								  "amount": 900.00,
								  "referenceId": "P2P-FAIL"
								}
								""".formatted(bob.getUserId())))
				.andExpect(status().is(422))
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

		assertThat(userRepository.findById(alice.getUserId()).orElseThrow().getDailyUsedAmount())
				.isEqualByComparingTo("200.00");

		// 4. Hold 150.00 -> Release 50.00 -> Settle 100.00
		MvcResult holdRes = mockMvc.perform(post("/api/wallets/me/holds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", "hold-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":150.00,\"referenceId\":\"BILL-1\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(250.00))
				.andExpect(jsonPath("$.heldBalanceAfter").value(150.00))
				.andReturn();

		JsonNode holdJson = objectMapper.readTree(holdRes.getResponse().getContentAsString());
		String aliceWalletId = holdJson.get("sourceWalletId").asString();

		mockMvc.perform(post("/api/wallets/holds/release")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.header("Idempotency-Key", "rel-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "walletId": "%s",
								  "amount": 50.00,
								  "referenceId": "BILL-1",
								  "reason": "Partial release"
								}
								""".formatted(aliceWalletId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(300.00))
				.andExpect(jsonPath("$.heldBalanceAfter").value(100.00));

		mockMvc.perform(post("/api/wallets/holds/settle")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("Idempotency-Key", "settle-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "walletId": "%s",
								  "amount": 100.00,
								  "referenceId": "BILL-1"
								}
								""".formatted(aliceWalletId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(300.00))
				.andExpect(jsonPath("$.heldBalanceAfter").value(0.00));

		// 5. Customer cannot call Support refund (403); Support refunds 100.00 -> Alice back to 400.00
		mockMvc.perform(post("/api/support/wallet-refunds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", "ref-unauth-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 100.00,
								  "referenceId": "BILL-1",
								  "reason": "Unauthorized attempt"
								}
								""".formatted(alice.getUserId())))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/support/wallet-refunds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.header("Idempotency-Key", "ref-ok-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 100.00,
								  "referenceId": "BILL-1",
								  "reason": "Approved dispute refund"
								}
								""".formatted(alice.getUserId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(400.00));

		assertThat(ledgerEntryRepository.findByWallet_WalletIdOrderByCreatedAtDesc(UUID.fromString(aliceWalletId)))
				.hasSizeGreaterThanOrEqualTo(7);
	}

	@Test
	void refundValidatesSettledAmountPreventsDoubleRefundAndRejectsUnknownReference() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User alice = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "rf-" + suffix);
		User support = createUser(Role.SUPPORT, VerificationLevel.VERIFIED, "rfs-" + suffix);
		User admin = createUser(Role.ADMIN, VerificationLevel.VERIFIED, "rfa-" + suffix);

		String aliceToken = tokenFor(alice);
		String supportToken = tokenFor(support);
		String adminToken = tokenFor(admin);

		mockMvc.perform(post("/api/wallets/me/top-up")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", "rf-top-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":500.00,\"cardReference\":\"CARD-RF\"}"))
				.andExpect(status().isOk());

		MvcResult holdRes = mockMvc.perform(post("/api/wallets/me/holds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
						.header("Idempotency-Key", "rf-hold-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":100.00,\"referenceId\":\"BILL-RF-" + suffix + "\"}"))
				.andExpect(status().isOk())
				.andReturn();

		String aliceWalletId = objectMapper.readTree(holdRes.getResponse().getContentAsString())
				.get("sourceWalletId").asString();

		mockMvc.perform(post("/api/wallets/holds/settle")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("Idempotency-Key", "rf-settle-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "walletId": "%s",
								  "amount": 100.00,
								  "referenceId": "BILL-RF-%s"
								}
								""".formatted(aliceWalletId, suffix)))
				.andExpect(status().isOk());

		// (b) Refund more than paid (100.01 > 100.00) must fail
		mockMvc.perform(post("/api/support/wallet-refunds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.header("Idempotency-Key", "rf-over-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 100.01,
								  "referenceId": "BILL-RF-%s",
								  "reason": "Over-refund"
								}
								""".formatted(alice.getUserId(), suffix)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OPERATION"))
				.andExpect(jsonPath("$.message").value("Refund exceeds paid amount"));

		// (a) First refund (100.00) succeeds, second refund with a different Idempotency-Key must fail
		mockMvc.perform(post("/api/support/wallet-refunds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.header("Idempotency-Key", "rf-1-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 100.00,
								  "referenceId": "BILL-RF-%s",
								  "reason": "Valid refund"
								}
								""".formatted(alice.getUserId(), suffix)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(500.00));

		mockMvc.perform(post("/api/support/wallet-refunds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.header("Idempotency-Key", "rf-2-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 10.00,
								  "referenceId": "BILL-RF-%s",
								  "reason": "Duplicate refund with new key"
								}
								""".formatted(alice.getUserId(), suffix)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OPERATION"))
				.andExpect(jsonPath("$.message").value("Refund exceeds paid amount"));

		// (c) Refund for unknown referenceId must fail with 404
		mockMvc.perform(post("/api/support/wallet-refunds")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.header("Idempotency-Key", "rf-unknown-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 10.00,
								  "referenceId": "UNKNOWN-REF-%s",
								  "reason": "Missing reference"
								}
								""".formatted(alice.getUserId(), suffix)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
	}

	@Test
	void agentCashInRequiresVerifiedCustomerAndCashOutCreditsAgentFloat() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User agent = createAgent("ag-" + suffix, new BigDecimal("50000.00"));
		User basicCust = createUser(Role.CUSTOMER, VerificationLevel.BASIC, "bc-" + suffix);
		User verifiedCust = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "vc-" + suffix);

		String agentToken = tokenFor(agent);

		// Fund Agent Float 1000.00 EGP
		mockMvc.perform(post("/api/agents/wallet/float/top-up")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
						.header("Idempotency-Key", "ag-topup-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"amount\":1000.00,\"cardReference\":\"AGENT-FUND\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(1000.00));

		// Cash-In to BASIC customer is rejected per FR-14
		mockMvc.perform(post("/api/agents/wallet/cash-in")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
						.header("Idempotency-Key", "ci-basic-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 200.00,
								  "referenceId": "CI-1"
								}
								""".formatted(basicCust.getUserId())))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCOUNT_UNVERIFIED"));

		// Cash-In 300.00 to VERIFIED customer succeeds (Agent float -> 700.00, Customer -> 300.00)
		mockMvc.perform(post("/api/agents/wallet/cash-in")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
						.header("Idempotency-Key", "ci-ver-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 300.00,
								  "referenceId": "CI-2"
								}
								""".formatted(verifiedCust.getUserId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(300.00));

		// Cash-Out 100.00 from VERIFIED customer (Customer -> 200.00, Agent float -> 800.00)
		mockMvc.perform(post("/api/agents/wallet/cash-out")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
						.header("Idempotency-Key", "co-ver-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "customerUserId": "%s",
								  "amount": 100.00,
								  "referenceId": "CO-1"
								}
								""".formatted(verifiedCust.getUserId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalanceAfter").value(200.00));

		mockMvc.perform(get("/api/agents/wallet/float")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.availableBalance").value(800.00));
	}

	private User createUser(Role role, VerificationLevel level, String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("01" + Math.abs(prefix.hashCode() % 1_000_000_000));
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

	private String tokenFor(User u) {
		return jwtService.generateToken(new AuthenticatedActor(u.getUserId(), u.getEmail(), u.getRole().name()));
	}
}
