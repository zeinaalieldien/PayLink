package com.paylink.paylink.pricing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Recorded agent commission earned on a completed fee-bearing transaction (FR-16).
 */
@Entity
@Table(name = "agent_commissions")
public class AgentCommission {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "commission_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID commissionId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "agent_user_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID agentUserId;

	@Column(name = "reference_id", nullable = false, unique = true, length = 100)
	private String referenceId;

	@Enumerated(EnumType.STRING)
	@Column(name = "service_category", nullable = false, length = 40)
	private ServiceCategory serviceCategory;

	@Column(name = "collected_fee", nullable = false, precision = 19, scale = 2)
	private BigDecimal collectedFee;

	@Column(name = "commission_percent", nullable = false, precision = 5, scale = 2)
	private BigDecimal commissionPercent;

	@Column(name = "commission_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal commissionAmount;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private CommissionStatus status;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "wallet_transaction_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID walletTransactionId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@PrePersist
	void prePersist() {
		if (createdAt == null) {
			createdAt = Instant.now();
		}
	}

	public UUID getCommissionId() {
		return commissionId;
	}

	public void setCommissionId(UUID commissionId) {
		this.commissionId = commissionId;
	}

	public UUID getAgentUserId() {
		return agentUserId;
	}

	public void setAgentUserId(UUID agentUserId) {
		this.agentUserId = agentUserId;
	}

	public String getReferenceId() {
		return referenceId;
	}

	public void setReferenceId(String referenceId) {
		this.referenceId = referenceId;
	}

	public ServiceCategory getServiceCategory() {
		return serviceCategory;
	}

	public void setServiceCategory(ServiceCategory serviceCategory) {
		this.serviceCategory = serviceCategory;
	}

	public BigDecimal getCollectedFee() {
		return collectedFee;
	}

	public void setCollectedFee(BigDecimal collectedFee) {
		this.collectedFee = collectedFee;
	}

	public BigDecimal getCommissionPercent() {
		return commissionPercent;
	}

	public void setCommissionPercent(BigDecimal commissionPercent) {
		this.commissionPercent = commissionPercent;
	}

	public BigDecimal getCommissionAmount() {
		return commissionAmount;
	}

	public void setCommissionAmount(BigDecimal commissionAmount) {
		this.commissionAmount = commissionAmount;
	}

	public CommissionStatus getStatus() {
		return status;
	}

	public void setStatus(CommissionStatus status) {
		this.status = status;
	}

	public UUID getWalletTransactionId() {
		return walletTransactionId;
	}

	public void setWalletTransactionId(UUID walletTransactionId) {
		this.walletTransactionId = walletTransactionId;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}
}
