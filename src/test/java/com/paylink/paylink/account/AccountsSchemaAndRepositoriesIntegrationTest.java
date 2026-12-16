package com.paylink.paylink.account;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.AccountTierLimit;
import com.paylink.paylink.account.entity.AgentLimitBreach;
import com.paylink.paylink.account.entity.AgentProfile;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.entity.VerificationRequest;
import com.paylink.paylink.account.entity.VerificationRequestStatus;
import com.paylink.paylink.account.repository.AccountTierLimitRepository;
import com.paylink.paylink.account.repository.AgentLimitBreachRepository;
import com.paylink.paylink.account.repository.AgentProfileRepository;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.account.repository.VerificationRequestRepository;
import com.paylink.paylink.audit.AuditLog;
import com.paylink.paylink.audit.AuditLogRepository;
import com.paylink.paylink.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class AccountsSchemaAndRepositoriesIntegrationTest {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private AccountTierLimitRepository tierLimitRepository;

	@Autowired
	private VerificationRequestRepository verificationRequestRepository;

	@Autowired
	private AgentProfileRepository agentProfileRepository;

	@Autowired
	private AgentLimitBreachRepository agentLimitBreachRepository;

	@Autowired
	private AuditLogRepository auditLogRepository;

	@Test
	void v2MigrationSeedsRolesPermissionsAndTierLimits() {
		Integer rolesCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM roles_permissions", Integer.class);
		assertThat(rolesCount).isEqualTo(9);

		AccountTierLimit basic = tierLimitRepository.findById(VerificationLevel.BASIC).orElseThrow();
		assertThat(basic.getDailyLimit()).isEqualByComparingTo("5000.00");
		assertThat(basic.getMinTransactionAmount()).isEqualByComparingTo("5.00");
		assertThat(basic.getMaxTransactionAmount()).isEqualByComparingTo("10000.00");

		AccountTierLimit verified = tierLimitRepository.findById(VerificationLevel.VERIFIED).orElseThrow();
		assertThat(verified.getDailyLimit()).isEqualByComparingTo("30000.00");
		assertThat(verified.getMinTransactionAmount()).isEqualByComparingTo("5.00");
		assertThat(verified.getMaxTransactionAmount()).isEqualByComparingTo("10000.00");
	}

	@Test
	void accountEntitiesAndRepositoriesPersistAndQueryCleanly() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);

		User customer = new User();
		customer.setFullName("Test Customer");
		customer.setEmail("cust-" + suffix + "@paylink.eg");
		customer.setPhoneNumber("010" + suffix);
		customer.setPasswordHash("hashed-pw");
		customer.setRole(Role.CUSTOMER);
		customer.setStatus(AccountStatus.ACTIVE);
		customer.setVerificationLevel(VerificationLevel.BASIC);
		customer = userRepository.saveAndFlush(customer);

		assertThat(userRepository.findByEmailIgnoreCase(customer.getEmail())).isPresent();
		assertThat(userRepository.existsByPhoneNumber(customer.getPhoneNumber())).isTrue();

		VerificationRequest request = new VerificationRequest();
		request.setUser(customer);
		request.setStatus(VerificationRequestStatus.PENDING);
		request.setNotes("KYC request");
		verificationRequestRepository.saveAndFlush(request);

		assertThat(verificationRequestRepository.existsByUser_UserIdAndStatus(
				customer.getUserId(), VerificationRequestStatus.PENDING)).isTrue();

		User agent = new User();
		agent.setFullName("Test Agent");
		agent.setEmail("agent-" + suffix + "@paylink.eg");
		agent.setPhoneNumber("011" + suffix);
		agent.setPasswordHash("hashed-pw");
		agent.setRole(Role.AGENT);
		agent.setStatus(AccountStatus.ACTIVE);
		agent.setVerificationLevel(VerificationLevel.VERIFIED);
		agent = userRepository.saveAndFlush(agent);

		AgentProfile profile = new AgentProfile();
		profile.setAgent(agent);
		profile.setDailyLimit(new BigDecimal("100000.00"));
		profile.setDailyUsedAmount(BigDecimal.ZERO);
		profile.setUsageDate(LocalDate.now());
		agentProfileRepository.saveAndFlush(profile);

		AgentLimitBreach breach = new AgentLimitBreach();
		breach.setAgent(agent);
		breach.setAttemptedAmount(new BigDecimal("150000.00"));
		breach.setDailyLimitAtTime(new BigDecimal("100000.00"));
		breach.setUsedAmountAtTime(BigDecimal.ZERO);
		agentLimitBreachRepository.saveAndFlush(breach);

		assertThat(agentLimitBreachRepository.findByAgent_UserIdOrderByCreatedAtDesc(agent.getUserId())).hasSize(1);

		AuditLog audit = new AuditLog();
		audit.setActorUserId(customer.getUserId());
		audit.setAction("STAGE1_TEST");
		audit.setEntityType("USER");
		audit.setEntityId(customer.getUserId().toString());
		audit.setCorrelationId("corr-stage1");
		audit.setDetails("Stage 1 persistence test");
		auditLogRepository.saveAndFlush(audit);

		assertThat(auditLogRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(
				"USER", customer.getUserId().toString())).hasSize(1);
	}
}
