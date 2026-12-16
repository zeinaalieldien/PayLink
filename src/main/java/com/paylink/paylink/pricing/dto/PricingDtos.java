package com.paylink.paylink.pricing.dto;

import com.paylink.paylink.pricing.entity.CommissionStatus;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.entity.SettlementStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class PricingDtos {

	private PricingDtos() {
	}

	public record FeeQuoteResponse(
			ServiceCategory serviceCategory,
			BigDecimal baseAmount,
			BigDecimal originalFee,
			BigDecimal discountAmount,
			BigDecimal finalFee,
			BigDecimal totalAmount,
			String appliedPromotionCode,
			FeeStrategyType strategyType
	) {
	}

	public record FeeRuleResponse(
			UUID ruleId,
			ServiceCategory serviceCategory,
			FeeStrategyType strategyType,
			BigDecimal flatAmount,
			BigDecimal ratePercent,
			BigDecimal minFee,
			BigDecimal thresholdAmount,
			BigDecimal aboveThresholdFee,
			boolean active
	) {
	}

	public record UpdateFeeRuleRequest(
			@NotNull(message = "Strategy type is required")
			FeeStrategyType strategyType,
			@DecimalMin(value = "0.00")
			BigDecimal flatAmount,
			@DecimalMin(value = "0.00")
			@DecimalMax(value = "100.00")
			BigDecimal ratePercent,
			@DecimalMin(value = "0.00")
			BigDecimal minFee,
			@DecimalMin(value = "0.00")
			BigDecimal thresholdAmount,
			@DecimalMin(value = "0.00")
			BigDecimal aboveThresholdFee,
			boolean active
	) {
	}

	public record PromotionRequest(
			@NotBlank(message = "Promotion code is required")
			@Size(max = 50)
			String code,
			ServiceCategory serviceCategory,
			boolean waiveFee,
			boolean autoApply,
			@NotNull(message = "validFrom is required")
			Instant validFrom,
			@NotNull(message = "validTo is required")
			Instant validTo,
			boolean active
	) {
	}

	public record PromotionResponse(
			UUID promotionId,
			String code,
			ServiceCategory serviceCategory,
			boolean waiveFee,
			boolean autoApply,
			Instant validFrom,
			Instant validTo,
			boolean active
	) {
	}

	public record CommissionRuleResponse(
			UUID ruleId,
			String ruleCode,
			BigDecimal commissionPercent,
			boolean active
	) {
	}

	public record UpdateCommissionRuleRequest(
			@NotNull(message = "Commission percentage is required")
			@DecimalMin(value = "0.00")
			@DecimalMax(value = "100.00")
			BigDecimal commissionPercent,
			boolean active
	) {
	}

	public record AwardCommissionRequest(
			@NotNull(message = "Agent user ID is required")
			UUID agentUserId,
			@NotBlank(message = "Reference ID is required")
			@Size(max = 100)
			String referenceId,
			@NotNull(message = "Service category is required")
			ServiceCategory serviceCategory,
			@NotNull(message = "Collected fee is required")
			@DecimalMin(value = "0.00")
			BigDecimal collectedFee,
			@NotNull(message = "Settlement status is required")
			SettlementStatus settlementStatus
	) {
	}

	public record AgentCommissionResponse(
			UUID commissionId,
			UUID agentUserId,
			String referenceId,
			ServiceCategory serviceCategory,
			BigDecimal collectedFee,
			BigDecimal commissionPercent,
			BigDecimal commissionAmount,
			CommissionStatus status,
			UUID walletTransactionId,
			Instant createdAt
	) {
	}
}
