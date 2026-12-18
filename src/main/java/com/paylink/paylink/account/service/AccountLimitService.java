package com.paylink.paylink.account.service;

import com.paylink.paylink.account.dto.AccountDtos.AgentSummaryResponse;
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
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Enforces and configures dynamic customer tier limits and agent daily limits (FR-2, FR-17).
 */
@Service
public class AccountLimitService {

	private final UserRepository userRepository;
	private final AccountTierLimitRepository tierLimitRepository;
	private final AgentProfileRepository agentProfileRepository;
	private final AgentLimitBreachRecorder breachRecorder;
	private final AuditService auditService;
	private final Clock clock;

	@Autowired
	public AccountLimitService(
			UserRepository userRepository,
			AccountTierLimitRepository tierLimitRepository,
			AgentProfileRepository agentProfileRepository,
			AgentLimitBreachRecorder breachRecorder,
			AuditService auditService,
			@Value("${paylink.app.timezone:Africa/Cairo}") String timezone
	) {
		this(userRepository, tierLimitRepository, agentProfileRepository, breachRecorder,
				auditService, Clock.system(ZoneId.of(timezone)));
	}

	AccountLimitService(
			UserRepository userRepository,
			AccountTierLimitRepository tierLimitRepository,
			AgentProfileRepository agentProfileRepository,
			AgentLimitBreachRecorder breachRecorder,
			AuditService auditService,
			Clock clock
	) {
		this.userRepository = userRepository;
		this.tierLimitRepository = tierLimitRepository;
		this.agentProfileRepository = agentProfileRepository;
		this.breachRecorder = breachRecorder;
		this.auditService = auditService;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<TierLimitResponse> getAllTierLimits() {
		return tierLimitRepository.findAll().stream()
				.map(this::toResponse)
				.toList();
	}

	@Transactional
	public TierLimitResponse updateTierLimit(
			VerificationLevel level,
			UpdateTierLimitRequest request,
			UUID adminUserId
	) {
		if (request.minTransactionAmount().compareTo(request.maxTransactionAmount()) > 0) {
			throw new InvalidOperationException("Minimum transaction amount cannot exceed maximum transaction amount");
		}
		AccountTierLimit limit = tierLimitRepository.findById(level)
				.orElseThrow(() -> new ResourceNotFoundException("Tier limit not found: " + level));

		limit.setDailyLimit(request.dailyLimit());
		limit.setMinTransactionAmount(request.minTransactionAmount());
		limit.setMaxTransactionAmount(request.maxTransactionAmount());
		AccountTierLimit saved = tierLimitRepository.save(limit);

		auditService.record(adminUserId, "TIER_LIMIT_UPDATED", "ACCOUNT_TIER_LIMIT", level.name(),
				"Updated daily=" + saved.getDailyLimit()
						+ ", min=" + saved.getMinTransactionAmount()
						+ ", max=" + saved.getMaxTransactionAmount());

		return toResponse(saved);
	}

	@Transactional
	public AgentSummaryResponse updateAgentDailyLimit(UUID agentUserId, BigDecimal dailyLimit, UUID adminUserId) {
		AgentProfile profile = agentProfileRepository.findById(agentUserId)
				.orElseThrow(() -> new ResourceNotFoundException("Agent profile not found: " + agentUserId));

		profile.setDailyLimit(dailyLimit);
		AgentProfile saved = agentProfileRepository.save(profile);
		User agent = saved.getAgent();

		auditService.record(adminUserId, "AGENT_LIMIT_UPDATED", "AGENT_PROFILE", agentUserId.toString(),
				"Updated agent daily limit to " + dailyLimit);

		return new AgentSummaryResponse(
				agent.getUserId(),
				agent.getFullName(),
				agent.getEmail(),
				agent.getStatus(),
				saved.getDailyLimit(),
				saved.getDailyUsedAmount()
		);
	}

	@Transactional
	public void validateAndConsumeCustomerLimit(UUID userId, BigDecimal amount) {
		User user = userRepository.findByIdForUpdate(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
		if (user.getStatus() != AccountStatus.ACTIVE) {
			throw new AccountBlockedException("Account is blocked");
		}

		AccountTierLimit limit = tierLimitRepository.findById(user.getVerificationLevel())
				.orElseThrow(() -> new ResourceNotFoundException("Tier limit not found: " + user.getVerificationLevel()));

		validateSingleTransactionBounds(amount, limit);

		LocalDate today = LocalDate.now(clock);
		BigDecimal usedToday = today.equals(user.getLimitUsageDate())
				? user.getDailyUsedAmount()
				: BigDecimal.ZERO;

		BigDecimal newTotal = usedToday.add(amount);
		if (newTotal.compareTo(limit.getDailyLimit()) > 0) {
			throw new LimitExceededException(
					"Daily limit of " + limit.getDailyLimit() + " EGP exceeded for tier " + user.getVerificationLevel()
			);
		}

		user.setDailyUsedAmount(newTotal);
		user.setLimitUsageDate(today);
		userRepository.save(user);
	}

	@Transactional
	public void validateAndConsumeAgentLimit(UUID agentUserId, BigDecimal amount) {
		AgentProfile profile = agentProfileRepository.findById(agentUserId)
				.orElseThrow(() -> new ResourceNotFoundException("Agent profile not found: " + agentUserId));
		User agent = profile.getAgent();
		if (agent.getStatus() != AccountStatus.ACTIVE) {
			throw new AccountBlockedException("Agent account is blocked");
		}
		if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Transaction amount must be positive");
		}

		LocalDate today = LocalDate.now(clock);
		BigDecimal usedToday = today.equals(profile.getUsageDate())
				? profile.getDailyUsedAmount()
				: BigDecimal.ZERO;

		BigDecimal newTotal = usedToday.add(amount);
		if (newTotal.compareTo(profile.getDailyLimit()) > 0) {
			breachRecorder.recordBreach(agent, amount, profile.getDailyLimit(), usedToday);
			throw new LimitExceededException("Agent daily limit of " + profile.getDailyLimit() + " EGP exceeded");
		}

		profile.setDailyUsedAmount(newTotal);
		profile.setUsageDate(today);
		agentProfileRepository.save(profile);
	}

	private void validateSingleTransactionBounds(BigDecimal amount, AccountTierLimit limit) {
		if (amount == null || amount.compareTo(limit.getMinTransactionAmount()) < 0) {
			throw new LimitExceededException(
					"Transaction amount must be at least " + limit.getMinTransactionAmount() + " EGP"
			);
		}
		if (amount.compareTo(limit.getMaxTransactionAmount()) > 0) {
			throw new LimitExceededException(
					"Single transaction cannot exceed " + limit.getMaxTransactionAmount() + " EGP"
			);
		}
	}

	private TierLimitResponse toResponse(AccountTierLimit limit) {
		return new TierLimitResponse(
				limit.getTierLevel(),
				limit.getDailyLimit(),
				limit.getMinTransactionAmount(),
				limit.getMaxTransactionAmount()
		);
	}
}
