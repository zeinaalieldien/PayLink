package com.paylink.paylink.account.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Agent daily limit and daily usage profile (FR-17).
 */
@Entity
@Table(name = "agent_profiles")
public class AgentProfile {

	@Id
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "agent_user_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID agentUserId;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@MapsId
	@JoinColumn(name = "agent_user_id")
	private User agent;

	@Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
	private BigDecimal dailyLimit;

	@Column(name = "daily_used_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal dailyUsedAmount = BigDecimal.ZERO;

	@Column(name = "usage_date", nullable = false)
	private LocalDate usageDate;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@PrePersist
	@PreUpdate
	void touchUpdatedAt() {
		updatedAt = Instant.now();
		if (dailyUsedAmount == null) {
			dailyUsedAmount = BigDecimal.ZERO;
		}
	}

	public UUID getAgentUserId() {
		return agentUserId;
	}

	public void setAgentUserId(UUID agentUserId) {
		this.agentUserId = agentUserId;
	}

	public User getAgent() {
		return agent;
	}

	public void setAgent(User agent) {
		this.agent = agent;
	}

	public BigDecimal getDailyLimit() {
		return dailyLimit;
	}

	public void setDailyLimit(BigDecimal dailyLimit) {
		this.dailyLimit = dailyLimit;
	}

	public BigDecimal getDailyUsedAmount() {
		return dailyUsedAmount;
	}

	public void setDailyUsedAmount(BigDecimal dailyUsedAmount) {
		this.dailyUsedAmount = dailyUsedAmount;
	}

	public LocalDate getUsageDate() {
		return usageDate;
	}

	public void setUsageDate(LocalDate usageDate) {
		this.usageDate = usageDate;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void setUpdatedAt(Instant updatedAt) {
		this.updatedAt = updatedAt;
	}
}
