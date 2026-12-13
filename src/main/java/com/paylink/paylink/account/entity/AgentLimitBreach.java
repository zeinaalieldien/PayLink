package com.paylink.paylink.account.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Recorded breach when an agent attempts a transaction exceeding their daily limit (FR-17).
 */
@Entity
@Table(name = "agent_limit_breaches")
public class AgentLimitBreach {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "breach_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID breachId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "agent_user_id", nullable = false)
	private User agent;

	@Column(name = "attempted_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal attemptedAmount;

	@Column(name = "daily_limit_at_time", nullable = false, precision = 19, scale = 2)
	private BigDecimal dailyLimitAtTime;

	@Column(name = "used_amount_at_time", nullable = false, precision = 19, scale = 2)
	private BigDecimal usedAmountAtTime;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@PrePersist
	void prePersist() {
		if (createdAt == null) {
			createdAt = Instant.now();
		}
	}

	public UUID getBreachId() {
		return breachId;
	}

	public void setBreachId(UUID breachId) {
		this.breachId = breachId;
	}

	public User getAgent() {
		return agent;
	}

	public void setAgent(User agent) {
		this.agent = agent;
	}

	public BigDecimal getAttemptedAmount() {
		return attemptedAmount;
	}

	public void setAttemptedAmount(BigDecimal attemptedAmount) {
		this.attemptedAmount = attemptedAmount;
	}

	public BigDecimal getDailyLimitAtTime() {
		return dailyLimitAtTime;
	}

	public void setDailyLimitAtTime(BigDecimal dailyLimitAtTime) {
		this.dailyLimitAtTime = dailyLimitAtTime;
	}

	public BigDecimal getUsedAmountAtTime() {
		return usedAmountAtTime;
	}

	public void setUsedAmountAtTime(BigDecimal usedAmountAtTime) {
		this.usedAmountAtTime = usedAmountAtTime;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}
}
