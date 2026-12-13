package com.paylink.paylink.pricing.service;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.pricing.dto.PricingDtos.AgentCommissionResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.CommissionRuleResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.UpdateCommissionRuleRequest;
import com.paylink.paylink.pricing.entity.AgentCommission;
import com.paylink.paylink.pricing.entity.CommissionRule;
import com.paylink.paylink.pricing.entity.CommissionStatus;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.entity.SettlementStatus;
import com.paylink.paylink.pricing.repository.AgentCommissionRepository;
import com.paylink.paylink.pricing.repository.CommissionRuleRepository;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.service.WalletService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Calculates and credits agent commissions (40% of actual collected fee) only after successful completion (FR-16).
 */
@Service
public class CommissionService {

	public static final String DEFAULT_RULE_CODE = "DEFAULT_AGENT_COMMISSION";
	private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
	private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

	private final CommissionRuleRepository commissionRuleRepository;
	private final AgentCommissionRepository agentCommissionRepository;
	private final AccountService accountService;
	private final WalletService walletService;
	private final AuditService auditService;

	public CommissionService(
			CommissionRuleRepository commissionRuleRepository,
			AgentCommissionRepository agentCommissionRepository,
			AccountService accountService,
			WalletService walletService,
			AuditService auditService
	) {
		this.commissionRuleRepository = commissionRuleRepository;
		this.agentCommissionRepository = agentCommissionRepository;
		this.accountService = accountService;
		this.walletService = walletService;
		this.auditService = auditService;
	}

	@Transactional
	public AgentCommissionResponse processCommission(
			UUID agentUserId,
			String referenceId,
			ServiceCategory category,
			BigDecimal collectedFee,
			SettlementStatus settlementStatus,
			String idempotencyKey
	) {
		if (settlementStatus != SettlementStatus.SUCCEEDED) {
			throw new InvalidOperationException(
					"Agent commission cannot be awarded for payment status: " + settlementStatus
			);
		}
		if (referenceId == null || referenceId.isBlank()) {
			throw new InvalidOperationException("Reference ID is required");
		}
		if (collectedFee == null || collectedFee.compareTo(BigDecimal.ZERO) < 0) {
			throw new InvalidOperationException("Collected fee cannot be negative");
		}

		Optional<AgentCommission> existing = agentCommissionRepository.findByReferenceId(referenceId.trim());
		if (existing.isPresent()) {
			return toResponse(existing.get());
		}

		User agent = accountService.requireActiveUser(agentUserId);
		if (agent.getRole() != Role.AGENT) {
			throw new InvalidOperationException("Target user is not an AGENT");
		}

		CommissionRule rule = loadDefaultRule();
		BigDecimal normalizedFee = collectedFee.setScale(2, RoundingMode.HALF_UP);
		BigDecimal commissionAmount = ZERO_MONEY;
		if (rule.isActive() && normalizedFee.compareTo(BigDecimal.ZERO) > 0) {
			commissionAmount = normalizedFee.multiply(rule.getCommissionPercent())
					.divide(ONE_HUNDRED, 2, RoundingMode.HALF_UP);
		}

		AgentCommission record = new AgentCommission();
		record.setAgentUserId(agentUserId);
		record.setReferenceId(referenceId.trim());
		record.setServiceCategory(category);
		record.setCollectedFee(normalizedFee);
		record.setCommissionPercent(rule.getCommissionPercent());
		record.setCommissionAmount(commissionAmount);

		if (commissionAmount.compareTo(BigDecimal.ZERO) > 0) {
			WalletOperationResponse creditOp = walletService.creditAgentCommission(
					agentUserId, commissionAmount, referenceId.trim(), idempotencyKey
			);
			record.setStatus(CommissionStatus.CREDITED);
			record.setWalletTransactionId(creditOp.transactionId());
		} else {
			record.setStatus(CommissionStatus.SKIPPED_NO_FEE);
		}

		AgentCommission saved = agentCommissionRepository.save(record);
		auditService.record(agentUserId, "COMMISSION_PROCESSED", "AGENT_COMMISSION",
				saved.getCommissionId().toString(),
				"status=" + saved.getStatus() + ", amount=" + saved.getCommissionAmount()
						+ ", collectedFee=" + normalizedFee + ", ref=" + referenceId);

		return toResponse(saved);
	}

	@Transactional(readOnly = true)
	public List<AgentCommissionResponse> getAgentCommissions(UUID agentUserId) {
		return agentCommissionRepository.findByAgentUserIdOrderByCreatedAtDesc(agentUserId).stream()
				.map(this::toResponse)
				.toList();
	}

	@Transactional(readOnly = true)
	public CommissionRuleResponse getDefaultCommissionRule() {
		return toRuleResponse(loadDefaultRule());
	}

	@Transactional
	public CommissionRuleResponse updateDefaultCommissionRule(UpdateCommissionRuleRequest request, UUID adminUserId) {
		CommissionRule rule = loadDefaultRule();
		rule.setCommissionPercent(request.commissionPercent().setScale(2, RoundingMode.HALF_UP));
		rule.setActive(request.active());
		CommissionRule saved = commissionRuleRepository.save(rule);

		auditService.record(adminUserId, "COMMISSION_RULE_UPDATED", "COMMISSION_RULE", saved.getRuleCode(),
				"Updated commissionPercent=" + saved.getCommissionPercent() + ", active=" + saved.isActive());
		return toRuleResponse(saved);
	}

	private CommissionRule loadDefaultRule() {
		return commissionRuleRepository.findByRuleCode(DEFAULT_RULE_CODE)
				.orElseThrow(() -> new ResourceNotFoundException("Commission rule not found: " + DEFAULT_RULE_CODE));
	}

	private CommissionRuleResponse toRuleResponse(CommissionRule rule) {
		return new CommissionRuleResponse(
				rule.getRuleId(), rule.getRuleCode(), rule.getCommissionPercent(), rule.isActive()
		);
	}

	private AgentCommissionResponse toResponse(AgentCommission c) {
		return new AgentCommissionResponse(
				c.getCommissionId(), c.getAgentUserId(), c.getReferenceId(),
				c.getServiceCategory(), c.getCollectedFee(), c.getCommissionPercent(),
				c.getCommissionAmount(), c.getStatus(), c.getWalletTransactionId(), c.getCreatedAt()
		);
	}
}
