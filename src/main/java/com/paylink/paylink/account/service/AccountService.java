package com.paylink.paylink.account.service;

import com.paylink.paylink.account.dto.AccountDtos.AccountProfileResponse;
import com.paylink.paylink.account.dto.AccountDtos.AgentSummaryResponse;
import com.paylink.paylink.account.dto.AccountDtos.CreateAgentRequest;
import com.paylink.paylink.account.dto.AuthDtos.AuthResponse;
import com.paylink.paylink.account.dto.AuthDtos.LoginRequest;
import com.paylink.paylink.account.dto.AuthDtos.RegisterRequest;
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
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.common.exception.UnverifiedAccountException;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.Role;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Manages customer registration, login, agent onboarding, account status, and profile queries.
 */
@Service
public class AccountService {

	private final UserRepository userRepository;
	private final AgentProfileRepository agentProfileRepository;
	private final AccountTierLimitRepository tierLimitRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final AuditService auditService;
	private final Clock clock;

	@Autowired
	public AccountService(
			UserRepository userRepository,
			AgentProfileRepository agentProfileRepository,
			AccountTierLimitRepository tierLimitRepository,
			PasswordEncoder passwordEncoder,
			JwtService jwtService,
			AuditService auditService,
			@Value("${paylink.app.timezone:Africa/Cairo}") String timezone
	) {
		this(userRepository, agentProfileRepository, tierLimitRepository, passwordEncoder,
				jwtService, auditService, Clock.system(ZoneId.of(timezone)));
	}

	AccountService(
			UserRepository userRepository,
			AgentProfileRepository agentProfileRepository,
			AccountTierLimitRepository tierLimitRepository,
			PasswordEncoder passwordEncoder,
			JwtService jwtService,
			AuditService auditService,
			Clock clock
	) {
		this.userRepository = userRepository;
		this.agentProfileRepository = agentProfileRepository;
		this.tierLimitRepository = tierLimitRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		this.auditService = auditService;
		this.clock = clock;
	}

	@Transactional
	public AuthResponse registerCustomer(RegisterRequest request) {
		String normalizedEmail = request.email().trim().toLowerCase();
		String normalizedPhone = request.phoneNumber().trim();
		ensureUniqueCredentials(normalizedEmail, normalizedPhone);

		User user = new User();
		user.setFullName(request.fullName().trim());
		user.setEmail(normalizedEmail);
		user.setPhoneNumber(normalizedPhone);
		user.setPasswordHash(passwordEncoder.encode(request.password()));
		user.setRole(Role.CUSTOMER);
		user.setStatus(AccountStatus.ACTIVE);
		user.setVerificationLevel(VerificationLevel.BASIC);

		User saved = userRepository.save(user);
		auditService.record(saved.getUserId(), "CUSTOMER_REGISTERED", "USER", saved.getUserId().toString(),
				"Customer registered with BASIC verification");

		return toAuthResponse(saved);
	}

	@Transactional(readOnly = true)
	public AuthResponse login(LoginRequest request) {
		User user = userRepository.findByEmailIgnoreCase(request.email().trim())
				.orElseThrow(() -> new BadCredentialsException("Invalid email or password"));

		if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			throw new BadCredentialsException("Invalid email or password");
		}
		if (user.getStatus() == AccountStatus.BLOCKED) {
			throw new AccountBlockedException("Account is blocked");
		}
		return toAuthResponse(user);
	}

	@Transactional
	public AgentSummaryResponse createAgent(CreateAgentRequest request, UUID adminUserId) {
		String normalizedEmail = request.email().trim().toLowerCase();
		String normalizedPhone = request.phoneNumber().trim();
		ensureUniqueCredentials(normalizedEmail, normalizedPhone);

		User agent = new User();
		agent.setFullName(request.fullName().trim());
		agent.setEmail(normalizedEmail);
		agent.setPhoneNumber(normalizedPhone);
		agent.setPasswordHash(passwordEncoder.encode(request.password()));
		agent.setRole(Role.AGENT);
		agent.setStatus(AccountStatus.ACTIVE);
		agent.setVerificationLevel(VerificationLevel.VERIFIED);
		User savedAgent = userRepository.save(agent);

		AgentProfile profile = new AgentProfile();
		profile.setAgent(savedAgent);
		profile.setDailyLimit(request.dailyLimit());
		profile.setDailyUsedAmount(BigDecimal.ZERO);
		profile.setUsageDate(LocalDate.now(clock));
		AgentProfile savedProfile = agentProfileRepository.save(profile);

		auditService.record(adminUserId, "AGENT_CREATED", "USER", savedAgent.getUserId().toString(),
				"Agent created with daily limit " + savedProfile.getDailyLimit());

		return new AgentSummaryResponse(
				savedAgent.getUserId(),
				savedAgent.getFullName(),
				savedAgent.getEmail(),
				savedAgent.getStatus(),
				savedProfile.getDailyLimit(),
				savedProfile.getDailyUsedAmount()
		);
	}

	@Transactional(readOnly = true)
	public AccountProfileResponse getAccountProfile(UUID userId) {
		User user = findUser(userId);
		AccountTierLimit tierLimit = tierLimitRepository.findById(user.getVerificationLevel())
				.orElseThrow(() -> new ResourceNotFoundException("Tier limits not found for " + user.getVerificationLevel()));

		LocalDate today = LocalDate.now(clock);
		BigDecimal effectiveDailyUsed = today.equals(user.getLimitUsageDate())
				? user.getDailyUsedAmount()
				: BigDecimal.ZERO;

		return new AccountProfileResponse(
				user.getUserId(),
				user.getFullName(),
				user.getPhoneNumber(),
				user.getEmail(),
				user.getRole(),
				user.getStatus(),
				user.getVerificationLevel(),
				effectiveDailyUsed,
				tierLimit.getDailyLimit(),
				tierLimit.getMinTransactionAmount(),
				tierLimit.getMaxTransactionAmount()
		);
	}

	@Transactional
	public void blockAccount(UUID targetUserId, UUID actorUserId, String reason) {
		User user = findUser(targetUserId);
		user.setStatus(AccountStatus.BLOCKED);
		userRepository.save(user);
		auditService.record(actorUserId, "ACCOUNT_BLOCKED", "USER", targetUserId.toString(), reason);
	}

	@Transactional
	public void unblockAccount(UUID targetUserId, UUID actorUserId, String reason) {
		User user = findUser(targetUserId);
		user.setStatus(AccountStatus.ACTIVE);
		userRepository.save(user);
		auditService.record(actorUserId, "ACCOUNT_UNBLOCKED", "USER", targetUserId.toString(), reason);
	}

	@Transactional(readOnly = true)
	public User requireActiveUser(UUID userId) {
		User user = findUser(userId);
		if (user.getStatus() != AccountStatus.ACTIVE) {
			throw new AccountBlockedException("Account is blocked");
		}
		return user;
	}

	@Transactional(readOnly = true)
	public User requireVerifiedActiveCustomer(UUID userId) {
		User user = requireActiveUser(userId);
		if (user.getVerificationLevel() != VerificationLevel.VERIFIED) {
			throw new UnverifiedAccountException("Customer account must be VERIFIED for this operation");
		}
		return user;
	}

	private User findUser(UUID userId) {
		return userRepository.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
	}

	private void ensureUniqueCredentials(String email, String phoneNumber) {
		if (userRepository.existsByEmailIgnoreCase(email)) {
			throw new InvalidOperationException("Email is already registered");
		}
		if (userRepository.existsByPhoneNumber(phoneNumber)) {
			throw new InvalidOperationException("Phone number is already registered");
		}
	}

	private AuthResponse toAuthResponse(User user) {
		String token = jwtService.generateToken(
				new AuthenticatedActor(user.getUserId(), user.getEmail(), user.getRole().name())
		);
		return new AuthResponse(
				user.getUserId(),
				user.getFullName(),
				user.getEmail(),
				user.getRole(),
				user.getStatus(),
				user.getVerificationLevel(),
				token
		);
	}
}
