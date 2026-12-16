package com.paylink.paylink.pricing;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.AgentProfile;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.AgentProfileRepository;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class PricingAndCommissionIntegrationTest {

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private AgentProfileRepository agentProfileRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private WalletService walletService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUpMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.apply(springSecurity())
				.build();
	}

	@Test
	void seededRulesPreviewPromotionWaiverSettleWithFeeAndAgentCommissionFlow() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser(Role.CUSTOMER, VerificationLevel.VERIFIED, "pc-" + suffix);
		User agent = createAgent("pa-" + suffix);
		User admin = createUser(Role.ADMIN, VerificationLevel.VERIFIED, "padm-" + suffix);

		String custToken = tokenFor(customer);
		String agentToken = tokenFor(agent);
		String adminToken = tokenFor(admin);

		// 1. Seeded fee preview checks
		mockMvc.perform(get("/api/fees/preview")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
						.param("serviceCategory", "ELECTRICITY")
						.param("amount", "100.00"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.finalFee").value(2.50))
				.andExpect(jsonPath("$.totalAmount").value(102.50));

		mockMvc.perform(get("/api/fees/preview")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
						.param("serviceCategory", "MOBILE")
						.param("amount", "50.00"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.finalFee").value(1.00));

		mockMvc.perform(get("/api/fees/preview")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
						.param("serviceCategory", "INTERNET")
						.param("amount", "200.00"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.finalFee").value(2.00));

		mockMvc.perform(get("/api/fees/preview")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
						.param("serviceCategory", "INTERNET")
						.param("amount", "200.01"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.finalFee").value(4.00));

		// 2. Customer cannot modify pricing rules (403 RBAC)
		mockMvc.perform(put("/api/admin/pricing/fee-rules/ELECTRICITY")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"strategyType\":\"FIXED\",\"flatAmount\":5.00,\"active\":true}"))
				.andExpect(status().isForbidden());

		// 3. End-to-end settleHoldWithFee + 40% agent commission on collected fee (2.50 -> 1.00)
		walletService.topUpCustomer(customer.getUserId(),
				new TopUpRequest(new BigDecimal("200.00"), "C-FEE"), "top-fee-" + suffix);
		WalletOperationResponse hold = walletService.holdFunds(customer.getUserId(),
				new HoldRequest(new BigDecimal("102.50"), "ELEC-1"), "hold-fee-" + suffix);
		walletService.settleHoldWithFee(
				customer.getUserId(), hold.sourceWalletId(),
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"ELEC-1", "settle-fee-" + suffix
		);

		WalletBalanceResponse custBal = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(custBal.availableBalance()).isEqualByComparingTo("97.50");
		assertThat(custBal.heldBalance()).isEqualByComparingTo("0.00");

		mockMvc.perform(post("/api/admin/pricing/commissions/award")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("Idempotency-Key", "comm-award-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "agentUserId": "%s",
								  "referenceId": "ELEC-1-%s",
								  "serviceCategory": "ELECTRICITY",
								  "collectedFee": 2.50,
								  "settlementStatus": "SUCCEEDED"
								}
								""".formatted(agent.getUserId(), suffix)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CREDITED"))
				.andExpect(jsonPath("$.commissionAmount").value(1.00));

		WalletBalanceResponse agentFloat = walletService.getBalance(agent.getUserId(), WalletType.AGENT_FLOAT);
		assertThat(agentFloat.availableBalance()).isEqualByComparingTo("1.00");

		mockMvc.perform(get("/api/agents/commissions")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].commissionAmount").value(1.00));

		// 4. Failed payment cannot earn commission
		mockMvc.perform(post("/api/admin/pricing/commissions/award")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.header("Idempotency-Key", "comm-fail-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "agentUserId": "%s",
								  "referenceId": "ELEC-FAIL-%s",
								  "serviceCategory": "ELECTRICITY",
								  "collectedFee": 2.50,
								  "settlementStatus": "FAILED"
								}
								""".formatted(agent.getUserId(), suffix)))
				.andExpect(status().isBadRequest());

		// 5. Admin creates an active promotion waiving Water fees dynamically
		String promoCode = "WATERFREE_" + suffix;
		Instant now = Instant.now();
		mockMvc.perform(post("/api/admin/pricing/promotions")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "code": "%s",
								  "serviceCategory": "WATER",
								  "waiveFee": true,
								  "autoApply": false,
								  "validFrom": "%s",
								  "validTo": "%s",
								  "active": true
								}
								""".formatted(promoCode, now.minusSeconds(60), now.plusSeconds(3600))))
				.andExpect(status().isCreated());

		mockMvc.perform(get("/api/fees/preview")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + custToken)
						.param("serviceCategory", "WATER")
						.param("amount", "80.00")
						.param("promoCode", promoCode))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.originalFee").value(2.50))
				.andExpect(jsonPath("$.discountAmount").value(2.50))
				.andExpect(jsonPath("$.finalFee").value(0.00))
				.andExpect(jsonPath("$.totalAmount").value(80.00));
	}

	private User createUser(Role role, VerificationLevel level, String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("017" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash(passwordEncoder.encode("secret123"));
		u.setRole(role);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(level);
		return userRepository.saveAndFlush(u);
	}

	private User createAgent(String prefix) {
		User agent = createUser(Role.AGENT, VerificationLevel.VERIFIED, prefix);
		AgentProfile profile = new AgentProfile();
		profile.setAgent(agent);
		profile.setDailyLimit(new BigDecimal("50000.00"));
		profile.setDailyUsedAmount(BigDecimal.ZERO);
		profile.setUsageDate(LocalDate.now(ZoneId.of("Africa/Cairo")));
		agentProfileRepository.saveAndFlush(profile);
		return agent;
	}

	private String tokenFor(User u) {
		return jwtService.generateToken(new AuthenticatedActor(u.getUserId(), u.getEmail(), u.getRole().name()));
	}
}
