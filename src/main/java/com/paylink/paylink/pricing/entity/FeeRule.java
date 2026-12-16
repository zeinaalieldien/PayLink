package com.paylink.paylink.pricing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Admin-configurable fee rule per service category (FR-25).
 */
@Entity
@Table(name = "fee_rules")
public class FeeRule {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "rule_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID ruleId;

	@Enumerated(EnumType.STRING)
	@Column(name = "service_category", nullable = false, unique = true, length = 40)
	private ServiceCategory serviceCategory;

	@Enumerated(EnumType.STRING)
	@Column(name = "strategy_type", nullable = false, length = 30)
	private FeeStrategyType strategyType;

	@Column(name = "flat_amount", precision = 19, scale = 2)
	private BigDecimal flatAmount;

	@Column(name = "rate_percent", precision = 7, scale = 4)
	private BigDecimal ratePercent;

	@Column(name = "min_fee", precision = 19, scale = 2)
	private BigDecimal minFee;

	@Column(name = "threshold_amount", precision = 19, scale = 2)
	private BigDecimal thresholdAmount;

	@Column(name = "above_threshold_fee", precision = 19, scale = 2)
	private BigDecimal aboveThresholdFee;

	@Column(name = "active", nullable = false)
	private boolean active = true;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@PrePersist
	@PreUpdate
	void touchUpdatedAt() {
		updatedAt = Instant.now();
	}

	public UUID getRuleId() {
		return ruleId;
	}

	public void setRuleId(UUID ruleId) {
		this.ruleId = ruleId;
	}

	public ServiceCategory getServiceCategory() {
		return serviceCategory;
	}

	public void setServiceCategory(ServiceCategory serviceCategory) {
		this.serviceCategory = serviceCategory;
	}

	public FeeStrategyType getStrategyType() {
		return strategyType;
	}

	public void setStrategyType(FeeStrategyType strategyType) {
		this.strategyType = strategyType;
	}

	public BigDecimal getFlatAmount() {
		return flatAmount;
	}

	public void setFlatAmount(BigDecimal flatAmount) {
		this.flatAmount = flatAmount;
	}

	public BigDecimal getRatePercent() {
		return ratePercent;
	}

	public void setRatePercent(BigDecimal ratePercent) {
		this.ratePercent = ratePercent;
	}

	public BigDecimal getMinFee() {
		return minFee;
	}

	public void setMinFee(BigDecimal minFee) {
		this.minFee = minFee;
	}

	public BigDecimal getThresholdAmount() {
		return thresholdAmount;
	}

	public void setThresholdAmount(BigDecimal thresholdAmount) {
		this.thresholdAmount = thresholdAmount;
	}

	public BigDecimal getAboveThresholdFee() {
		return aboveThresholdFee;
	}

	public void setAboveThresholdFee(BigDecimal aboveThresholdFee) {
		this.aboveThresholdFee = aboveThresholdFee;
	}

	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void setUpdatedAt(Instant updatedAt) {
		this.updatedAt = updatedAt;
	}
}
