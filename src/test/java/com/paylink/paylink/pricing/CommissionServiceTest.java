package com.paylink.paylink.pricing;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.pricing.dto.PricingDtos.AgentCommissionResponse;
import com.paylink.paylink.pricing.entity.AgentCommission;
import com.paylink.paylink.pricing.entity.CommissionRule;
import com.paylink.paylink.pricing.entity.CommissionStatus;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.entity.SettlementStatus;
import com.paylink.paylink.pricing.repository.AgentCommissionRepository;
import com.paylink.paylink.pricing.repository.CommissionRuleRepository;
import com.paylink.paylink.pricing.service.CommissionService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletTransactionStatus;
import com.paylink.paylink.wallet.entity.WalletTransactionType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommissionServiceTest {

	@Mock
	private CommissionRuleRepository ruleRepository;
	@Mock
	private AgentCommissionRepository commissionRepository;
	@Mock
	private AccountService accountService;
	@Mock
	private WalletService walletService;
	@Mock
	private AuditService auditService;

	private CommissionService service;

	@BeforeEach
	void setUp() {
		service = new CommissionService(
				ruleRepository, commissionRepository, accountService, walletService, auditService
		);
	}

	@Test
	void awardsFortyPercentOfCollectedFeeOnlyOnSucceededPayment() {
		UUID agentId = UUID.randomUUID();
		User agent = buildAgent(agentId);
		CommissionRule rule = defaultRule("40.00", true);

		when(commissionRepository.findByReferenceId("PAY-1")).thenReturn(Optional.empty());
		when(accountService.requireActiveUser(agentId)).thenReturn(agent);
		when(ruleRepository.findByRuleCode(CommissionService.DEFAULT_RULE_CODE)).thenReturn(Optional.of(rule));

		UUID walletTxId = UUID.randomUUID();
		when(walletService.creditAgentCommission(eq(agentId), eq(new BigDecimal("1.00")), eq("PAY-1"), eq("k-1")))
				.thenReturn(new WalletOperationResponse(
						walletTxId, WalletTransactionType.COMMISSION_CREDIT,
						UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("1.00"),
						"PAY-1", WalletTransactionStatus.COMPLETED, new BigDecimal("1.00"), BigDecimal.ZERO, Instant.now()
				));
		when(commissionRepository.save(any())).thenAnswer(inv -> {
			AgentCommission ac = inv.getArgument(0);
			ac.setCommissionId(UUID.randomUUID());
			return ac;
		});

		AgentCommissionResponse response = service.processCommission(
				agentId, "PAY-1", ServiceCategory.ELECTRICITY,
				new BigDecimal("2.50"), SettlementStatus.SUCCEEDED, "k-1"
		);

		assertThat(response.status()).isEqualTo(CommissionStatus.CREDITED);
		assertThat(response.commissionAmount()).isEqualByComparingTo("1.00");
		assertThat(response.walletTransactionId()).isEqualTo(walletTxId);
		verify(walletService).creditAgentCommission(agentId, new BigDecimal("1.00"), "PAY-1", "k-1");
	}

	@Test
	void promotionalWaivedFeeAwardsZeroCommissionAndSkipsWalletCredit() {
		UUID agentId = UUID.randomUUID();
		User agent = buildAgent(agentId);
		CommissionRule rule = defaultRule("40.00", true);

		when(commissionRepository.findByReferenceId("PAY-PROMO")).thenReturn(Optional.empty());
		when(accountService.requireActiveUser(agentId)).thenReturn(agent);
		when(ruleRepository.findByRuleCode(CommissionService.DEFAULT_RULE_CODE)).thenReturn(Optional.of(rule));
		when(commissionRepository.save(any())).thenAnswer(inv -> {
			AgentCommission ac = inv.getArgument(0);
			ac.setCommissionId(UUID.randomUUID());
			return ac;
		});

		AgentCommissionResponse response = service.processCommission(
				agentId, "PAY-PROMO", ServiceCategory.ELECTRICITY,
				BigDecimal.ZERO, SettlementStatus.SUCCEEDED, "k-promo"
		);

		assertThat(response.status()).isEqualTo(CommissionStatus.SKIPPED_NO_FEE);
		assertThat(response.commissionAmount()).isEqualByComparingTo("0.00");
		verifyNoInteractions(walletService);
	}

	@Test
	void rejectsCommissionForFailedUnknownAndRejectedPayments() {
		UUID agentId = UUID.randomUUID();

		for (SettlementStatus invalidStatus : new SettlementStatus[]{
				SettlementStatus.FAILED, SettlementStatus.UNKNOWN, SettlementStatus.REJECTED
		}) {
			assertThatThrownBy(() -> service.processCommission(
					agentId, "PAY-BAD", ServiceCategory.WATER,
					new BigDecimal("2.50"), invalidStatus, "k-bad"
			)).isInstanceOf(InvalidOperationException.class);
		}
		verifyNoInteractions(walletService, commissionRepository);
	}

	private User buildAgent(UUID id) {
		User u = new User();
		u.setUserId(id);
		u.setRole(Role.AGENT);
		u.setStatus(AccountStatus.ACTIVE);
		return u;
	}

	private CommissionRule defaultRule(String percent, boolean active) {
		CommissionRule r = new CommissionRule();
		r.setRuleCode(CommissionService.DEFAULT_RULE_CODE);
		r.setCommissionPercent(new BigDecimal(percent));
		r.setActive(active);
		return r;
	}
}
