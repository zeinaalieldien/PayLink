package com.paylink.paylink.account.service;

import com.paylink.paylink.account.dto.AccountDtos.TierLimitResponse;
import com.paylink.paylink.account.dto.AccountDtos.UpdateTierLimitRequest;
import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.AccountTierLimit;
import com.paylink.paylink.account.entity.AgentProfile;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.AccountTierLimitRepository;
import com.paylink.paylink.account.repository.AgentProfileRepository;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.AccountBlockedException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.LimitExceededException;
import com.paylink.paylink.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountLimitServiceTest {

	private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
	private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), CAIRO);

	@Mock
	private UserRepository userRepository;
	@Mock
	private AccountTierLimitRepository tierLimitRepository;
	@Mock
	private AgentProfileRepository agentProfileRepository;
	@Mock
	private AgentLimitBreachRecorder breachRecorder;
	@Mock
	private AuditService auditService;

	private AccountLimitService service;

	@BeforeEach
	void setUp() {
		service = new AccountLimitService(
				userRepository,
				tierLimitRepository,
				agentProfileRepository,
				breachRecorder,
				auditService,
				FIXED_CLOCK
		);
	}

	@Test
	void basicCustomerEnforcesMinMaxAndDaily5000Limit() {
		User user = buildCustomer(VerificationLevel.BASIC, AccountStatus.ACTIVE);
		AccountTierLimit basicLimit = buildTierLimit(VerificationLevel.BASIC, "5000.00", "5.00", "10000.00");

		when(userRepository.findByIdForUpdate(user.getUserId())).thenReturn(Optional.of(user));
		when(tierLimitRepository.findById(VerificationLevel.BASIC)).thenReturn(Optional.of(basicLimit));

		assertThatThrownBy(() -> service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("4.99")))
				.isInstanceOf(LimitExceededException.class)
				.hasMessageContaining("5.00");

		service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("5000.00"));
		assertThat(user.getDailyUsedAmount()).isEqualByComparingTo("5000.00");

		assertThatThrownBy(() -> service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("5.00")))
				.isInstanceOf(LimitExceededException.class)
				.hasMessageContaining("5000.00");
	}

	@Test
	void verifiedCustomerEnforcesMaxSingle10000AndDaily30000Limit() {
		User user = buildCustomer(VerificationLevel.VERIFIED, AccountStatus.ACTIVE);
		AccountTierLimit verifiedLimit = buildTierLimit(VerificationLevel.VERIFIED, "30000.00", "5.00", "10000.00");

		when(userRepository.findByIdForUpdate(user.getUserId())).thenReturn(Optional.of(user));
		when(tierLimitRepository.findById(VerificationLevel.VERIFIED)).thenReturn(Optional.of(verifiedLimit));

		assertThatThrownBy(() -> service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("10000.01")))
				.isInstanceOf(LimitExceededException.class)
				.hasMessageContaining("10000.00");

		service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("10000.00"));
		service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("10000.00"));
		service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("10000.00"));
		assertThat(user.getDailyUsedAmount()).isEqualByComparingTo("30000.00");

		assertThatThrownBy(() -> service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("5.00")))
				.isInstanceOf(LimitExceededException.class);
	}

	@Test
	void customerDailyUsageResetsOnNewDay() {
		User user = buildCustomer(VerificationLevel.BASIC, AccountStatus.ACTIVE);
		user.setDailyUsedAmount(new BigDecimal("4900.00"));
		user.setLimitUsageDate(LocalDate.now(FIXED_CLOCK).minusDays(1));
		AccountTierLimit basicLimit = buildTierLimit(VerificationLevel.BASIC, "5000.00", "5.00", "10000.00");

		when(userRepository.findByIdForUpdate(user.getUserId())).thenReturn(Optional.of(user));
		when(tierLimitRepository.findById(VerificationLevel.BASIC)).thenReturn(Optional.of(basicLimit));

		service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("1000.00"));
		assertThat(user.getDailyUsedAmount()).isEqualByComparingTo("1000.00");
		assertThat(user.getLimitUsageDate()).isEqualTo(LocalDate.now(FIXED_CLOCK));
	}

	@Test
	void blockedCustomerIsRejected() {
		User user = buildCustomer(VerificationLevel.VERIFIED, AccountStatus.BLOCKED);
		when(userRepository.findByIdForUpdate(user.getUserId())).thenReturn(Optional.of(user));

		assertThatThrownBy(() -> service.validateAndConsumeCustomerLimit(user.getUserId(), new BigDecimal("100.00")))
				.isInstanceOf(AccountBlockedException.class);
	}

	@Test
	void agentDailyLimitRecordsBreachWhenExceeded() {
		User agent = buildCustomer(VerificationLevel.VERIFIED, AccountStatus.ACTIVE);
		agent.setRole(Role.AGENT);

		AgentProfile profile = new AgentProfile();
		profile.setAgentUserId(agent.getUserId());
		profile.setAgent(agent);
		profile.setDailyLimit(new BigDecimal("10000.00"));
		profile.setDailyUsedAmount(new BigDecimal("9500.00"));
		profile.setUsageDate(LocalDate.now(FIXED_CLOCK));

		when(agentProfileRepository.findById(agent.getUserId())).thenReturn(Optional.of(profile));

		assertThatThrownBy(() -> service.validateAndConsumeAgentLimit(agent.getUserId(), new BigDecimal("600.00")))
				.isInstanceOf(LimitExceededException.class);

		verify(breachRecorder).recordBreach(
				eq(agent),
				eq(new BigDecimal("600.00")),
				eq(new BigDecimal("10000.00")),
				eq(new BigDecimal("9500.00"))
		);
	}

	@Test
	void adminUpdateTierLimitRejectsMinGreaterThanMaxAndAuditsValidChange() {
		UUID adminId = UUID.randomUUID();
		AccountTierLimit basic = buildTierLimit(VerificationLevel.BASIC, "5000.00", "5.00", "10000.00");
		when(tierLimitRepository.findById(VerificationLevel.BASIC)).thenReturn(Optional.of(basic));
		when(tierLimitRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

		assertThatThrownBy(() -> service.updateTierLimit(
				VerificationLevel.BASIC,
				new UpdateTierLimitRequest(new BigDecimal("6000.00"), new BigDecimal("500.00"), new BigDecimal("100.00")),
				adminId
		)).isInstanceOf(InvalidOperationException.class);

		TierLimitResponse updated = service.updateTierLimit(
				VerificationLevel.BASIC,
				new UpdateTierLimitRequest(new BigDecimal("8000.00"), new BigDecimal("10.00"), new BigDecimal("10000.00")),
				adminId
		);
		assertThat(updated.dailyLimit()).isEqualByComparingTo("8000.00");
		assertThat(updated.minTransactionAmount()).isEqualByComparingTo("10.00");
		verify(auditService).record(eq(adminId), eq("TIER_LIMIT_UPDATED"), eq("ACCOUNT_TIER_LIMIT"), eq("BASIC"), any());
	}

	private User buildCustomer(VerificationLevel level, AccountStatus status) {
		User user = new User();
		user.setUserId(UUID.randomUUID());
		user.setEmail("user@paylink.eg");
		user.setRole(Role.CUSTOMER);
		user.setStatus(status);
		user.setVerificationLevel(level);
		user.setDailyUsedAmount(BigDecimal.ZERO);
		return user;
	}

	private AccountTierLimit buildTierLimit(VerificationLevel level, String daily, String min, String max) {
		AccountTierLimit limit = new AccountTierLimit();
		limit.setTierLevel(level);
		limit.setDailyLimit(new BigDecimal(daily));
		limit.setMinTransactionAmount(new BigDecimal(min));
		limit.setMaxTransactionAmount(new BigDecimal(max));
		return limit;
	}
}
