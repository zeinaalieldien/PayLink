package com.paylink.paylink.account.dto;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.entity.VerificationRequestStatus;
import com.paylink.paylink.security.Role;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class AccountDtos {

	private AccountDtos() {
	}

	public record AccountProfileResponse(
			UUID userId,
			String fullName,
			String phoneNumber,
			String email,
			Role role,
			AccountStatus status,
			VerificationLevel verificationLevel,
			BigDecimal dailyUsedAmount,
			BigDecimal dailyLimit,
			BigDecimal minTransactionAmount,
			BigDecimal maxTransactionAmount
	) {
	}

	public record CreateAgentRequest(
			@NotBlank(message = "Full name is required")
			@Size(max = 150)
			String fullName,
			@NotBlank(message = "Phone number is required")
			@Size(max = 30)
			String phoneNumber,
			@NotBlank(message = "Email is required")
			@Email(message = "Email must be valid")
			@Size(max = 150)
			String email,
			@NotBlank(message = "Password is required")
			@Size(min = 6, max = 100)
			String password,
			@NotNull(message = "Daily limit is required")
			@DecimalMin(value = "5.00", message = "Daily limit must be at least 5.00 EGP")
			BigDecimal dailyLimit
	) {
	}

	public record AgentSummaryResponse(
			UUID agentUserId,
			String fullName,
			String email,
			AccountStatus status,
			BigDecimal dailyLimit,
			BigDecimal dailyUsedAmount
	) {
	}

	public record VerificationUpgradeRequest(
			@Size(max = 500)
			String notes
	) {
	}

	public record VerificationDecisionRequest(
			@Size(max = 500)
			String reason
	) {
	}

	public record VerificationRequestResponse(
			UUID requestId,
			UUID userId,
			VerificationRequestStatus status,
			String notes,
			UUID reviewedBy,
			String rejectionReason,
			Instant createdAt,
			Instant reviewedAt
	) {
	}

	public record TierLimitResponse(
			VerificationLevel tierLevel,
			BigDecimal dailyLimit,
			BigDecimal minTransactionAmount,
			BigDecimal maxTransactionAmount
	) {
	}

	public record UpdateTierLimitRequest(
			@NotNull(message = "Daily limit is required")
			@DecimalMin(value = "1.00", message = "Daily limit must be positive")
			BigDecimal dailyLimit,
			@NotNull(message = "Minimum transaction amount is required")
			@DecimalMin(value = "1.00", message = "Minimum transaction amount must be positive")
			BigDecimal minTransactionAmount,
			@NotNull(message = "Maximum transaction amount is required")
			@DecimalMin(value = "1.00", message = "Maximum transaction amount must be positive")
			BigDecimal maxTransactionAmount
	) {
	}

	public record UpdateAgentLimitRequest(
			@NotNull(message = "Daily limit is required")
			@DecimalMin(value = "1.00", message = "Daily limit must be positive")
			BigDecimal dailyLimit
	) {
	}

	public record AccountStatusChangeRequest(
			@Size(max = 500)
			String reason
	) {
	}
}
