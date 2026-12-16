package com.paylink.paylink.account;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.AgentLimitBreachRepository;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.account.service.AccountLimitService;
import com.paylink.paylink.audit.AuditLogRepository;
import com.paylink.paylink.common.exception.LimitExceededException;
import com.paylink.paylink.common.security.AuthenticatedActor;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class AccountAndLimitsIntegrationTest {

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private ObjectMapper objectMapper;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private AccountLimitService accountLimitService;
	@Autowired
	private AgentLimitBreachRepository breachRepository;
	@Autowired
	private AuditLogRepository auditLogRepository;
	@Autowired
	private com.paylink.paylink.account.repository.AgentProfileRepository agentProfileRepository;

	private MockMvc mockMvc;

	@BeforeEach
	void setUpMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.apply(springSecurity())
				.build();
	}

	@Test
	void fullRegistrationLoginVerificationAndLimitLifecycle() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		String email = "cust-" + suffix + "@paylink.eg";
		String phone = "010" + suffix;

		// 1. Register customer (starts BASIC & ACTIVE)
		MvcResult regResult = mockMvc.perform(post("/api/auth/register")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "fullName": "Nadia Customer",
								  "phoneNumber": "%s",
								  "email": "%s",
								  "password": "password123"
								}
								""".formatted(phone, email)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.verificationLevel").value("BASIC"))
				.andExpect(jsonPath("$.role").value("CUSTOMER"))
				.andExpect(jsonPath("$.token").isNotEmpty())
				.andReturn();

		JsonNode regJson = objectMapper.readTree(regResult.getResponse().getContentAsString());
		UUID customerId = UUID.fromString(regJson.get("userId").asString());

		// 2. Login with created credentials
		MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "password123"
								}
								""".formatted(email)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.token").isNotEmpty())
				.andReturn();

		String customerToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
				.get("token").asString();

		// 3. View profile -> BASIC 5,000 daily limit
		mockMvc.perform(get("/api/accounts/me")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verificationLevel").value("BASIC"))
				.andExpect(jsonPath("$.dailyLimit").value(5000.00))
				.andExpect(jsonPath("$.minTransactionAmount").value(5.00))
				.andExpect(jsonPath("$.maxTransactionAmount").value(10000.00));

		// 4. Customer requests verification upgrade (stays BASIC until Admin approves)
		MvcResult reqResult = mockMvc.perform(post("/api/accounts/me/verification-requests")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"notes\":\"ID uploaded\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andReturn();

		String requestId = objectMapper.readTree(reqResult.getResponse().getContentAsString())
				.get("requestId").asString();

		// Customer cannot approve own request
		mockMvc.perform(post("/api/admin/verification-requests/" + requestId + "/approve")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isForbidden());

		// 5. Admin approves verification -> customer becomes VERIFIED (30,000 daily)
		String adminToken = createActorToken(Role.ADMIN, suffix);
		mockMvc.perform(post("/api/admin/verification-requests/" + requestId + "/approve")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("APPROVED"));

		mockMvc.perform(get("/api/accounts/me")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.verificationLevel").value("VERIFIED"))
				.andExpect(jsonPath("$.dailyLimit").value(30000.00));

		assertThat(auditLogRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(
				"VERIFICATION_REQUEST", requestId)).hasSize(2);

		// 6. Admin dynamically updates BASIC tier limit without redeployment
		mockMvc.perform(put("/api/admin/limits/tiers/BASIC")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "dailyLimit": 7500.00,
								  "minTransactionAmount": 5.00,
								  "maxTransactionAmount": 10000.00
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.dailyLimit").value(7500.00));

		// 7. Support blocks customer -> subsequent login fails with 403 ACCOUNT_BLOCKED
		String supportToken = createActorToken(Role.SUPPORT, suffix);
		mockMvc.perform(patch("/api/support/accounts/" + customerId + "/block")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"Suspicious activity\"}"))
				.andExpect(status().isNoContent());

		mockMvc.perform(post("/api/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "email": "%s",
								  "password": "password123"
								}
								""".formatted(email)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void adminCreatesAgentAndDailyLimitBreachIsRecorded() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User admin = createActor(Role.ADMIN, suffix);
		String adminToken = jwtService.generateToken(
				new AuthenticatedActor(admin.getUserId(), admin.getEmail(), Role.ADMIN.name())
		);
		UUID agentId = null;
		try {
			MvcResult agentResult = mockMvc.perform(post("/api/admin/agents")
							.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{
									  "fullName": "Cairo Agent",
									  "phoneNumber": "012%s",
									  "email": "agent-%s@paylink.eg",
									  "password": "password123",
									  "dailyLimit": 1000.00
									}
									""".formatted(suffix, suffix)))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.dailyLimit").value(1000.00))
					.andReturn();

			agentId = UUID.fromString(
					objectMapper.readTree(agentResult.getResponse().getContentAsString()).get("agentUserId").asString()
			);

			accountLimitService.validateAndConsumeAgentLimit(agentId, new BigDecimal("600.00"));
			UUID finalAgentId = agentId;
			assertThatThrownBy(() -> accountLimitService.validateAndConsumeAgentLimit(finalAgentId, new BigDecimal("500.00")))
					.isInstanceOf(LimitExceededException.class);

			assertThat(breachRepository.findByAgent_UserIdOrderByCreatedAtDesc(agentId)).isNotEmpty();
		} finally {
			if (agentId != null) {
				breachRepository.deleteAll(breachRepository.findByAgent_UserIdOrderByCreatedAtDesc(agentId));
				agentProfileRepository.deleteById(agentId);
				auditLogRepository.deleteAll(auditLogRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(
						"USER", agentId.toString()));
				userRepository.deleteById(agentId);
			}
			userRepository.deleteById(admin.getUserId());
		}
	}

	private String createActorToken(Role role, String suffix) {
		User actor = createActor(role, suffix);
		return jwtService.generateToken(new AuthenticatedActor(actor.getUserId(), actor.getEmail(), role.name()));
	}

	private User createActor(Role role, String suffix) {
		User actor = new User();
		actor.setFullName(role.name() + " User");
		actor.setEmail(role.name().toLowerCase() + "-" + suffix + "@paylink.eg");
		actor.setPhoneNumber("015" + role.ordinal() + suffix.substring(0, 7));
		actor.setPasswordHash(passwordEncoder.encode("secret123"));
		actor.setRole(role);
		actor.setStatus(AccountStatus.ACTIVE);
		actor.setVerificationLevel(VerificationLevel.VERIFIED);
		return userRepository.saveAndFlush(actor);
	}
}
