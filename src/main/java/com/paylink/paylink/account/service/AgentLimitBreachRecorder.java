package com.paylink.paylink.account.service;

import com.paylink.paylink.account.entity.AgentLimitBreach;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.repository.AgentLimitBreachRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Persists agent daily limit breaches in a separate transaction so records survive caller rollback (FR-17).
 */
@Component
public class AgentLimitBreachRecorder {

	private final AgentLimitBreachRepository breachRepository;

	public AgentLimitBreachRecorder(AgentLimitBreachRepository breachRepository) {
		this.breachRepository = breachRepository;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void recordBreach(User agent, BigDecimal attemptedAmount, BigDecimal dailyLimit, BigDecimal usedAmount) {
		AgentLimitBreach breach = new AgentLimitBreach();
		breach.setAgent(agent);
		breach.setAttemptedAmount(attemptedAmount);
		breach.setDailyLimitAtTime(dailyLimit);
		breach.setUsedAmountAtTime(usedAmount);
		breachRepository.save(breach);
	}
}
