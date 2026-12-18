package com.paylink.paylink.biller.dto;

import com.paylink.paylink.pricing.entity.ServiceCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Request and response DTOs for the Biller Catalog module.
 */
public final class BillerDtos {

	private BillerDtos() {
	}

	public record CreateBillerRequest(
			@NotBlank(message = "Biller code is required")
			@Size(max = 50, message = "Biller code must not exceed 50 characters")
			String code,
			@NotBlank(message = "Biller name is required")
			@Size(max = 150, message = "Biller name must not exceed 150 characters")
			String name,
			@Size(max = 500, message = "Description must not exceed 500 characters")
			String description,
			Boolean active,
			List<@Valid BillerServiceRequest> services
	) {
	}

	public record UpdateBillerRequest(
			@NotBlank(message = "Biller code is required")
			@Size(max = 50, message = "Biller code must not exceed 50 characters")
			String code,
			@NotBlank(message = "Biller name is required")
			@Size(max = 150, message = "Biller name must not exceed 150 characters")
			String name,
			@Size(max = 500, message = "Description must not exceed 500 characters")
			String description,
			@NotNull(message = "Active status is required")
			Boolean active
	) {
	}

	public record StatusUpdateRequest(
			@NotNull(message = "Active status is required")
			Boolean active
	) {
	}

	public record BillerServiceRequest(
			@NotBlank(message = "Service code is required")
			@Size(max = 60, message = "Service code must not exceed 60 characters")
			String serviceCode,
			@NotBlank(message = "Service name is required")
			@Size(max = 150, message = "Service name must not exceed 150 characters")
			String name,
			@Size(max = 500, message = "Description must not exceed 500 characters")
			String description,
			@NotNull(message = "Service category is required")
			ServiceCategory serviceCategory,
			@NotNull(message = "Minimum amount is required")
			@DecimalMin(value = "0.01", message = "Minimum amount must be greater than 0.00")
			BigDecimal minAmount,
			@NotNull(message = "Maximum amount is required")
			@DecimalMin(value = "0.01", message = "Maximum amount must be greater than 0.00")
			BigDecimal maxAmount,
			Boolean active,
			List<@Valid BillerServiceFieldRequest> requiredFields
	) {
	}

	public record BillerServiceFieldRequest(
			@NotBlank(message = "Field key is required")
			@Size(max = 60, message = "Field key must not exceed 60 characters")
			String fieldKey,
			@NotBlank(message = "Field label is required")
			@Size(max = 120, message = "Field label must not exceed 120 characters")
			String label,
			@NotBlank(message = "Field type is required")
			@Size(max = 30, message = "Field type must not exceed 30 characters")
			String fieldType,
			Boolean required,
			@Size(max = 255, message = "Validation regex must not exceed 255 characters")
			String validationRegex,
			Integer displayOrder
	) {
	}

	public record ValidatePaymentEligibilityRequest(
			@NotNull(message = "Amount is required")
			@DecimalMin(value = "0.01", message = "Amount must be greater than 0.00")
			BigDecimal amount,
			Map<String, String> inputs
	) {
	}

	public record BillerServiceFieldResponse(
			UUID fieldId,
			String fieldKey,
			String label,
			String fieldType,
			boolean required,
			String validationRegex,
			int displayOrder
	) {
	}

	public record BillerServiceResponse(
			UUID serviceId,
			UUID billerId,
			String serviceCode,
			String name,
			String description,
			ServiceCategory serviceCategory,
			BigDecimal minAmount,
			BigDecimal maxAmount,
			boolean active,
			List<BillerServiceFieldResponse> requiredFields
	) {
	}

	public record BillerResponse(
			UUID billerId,
			String code,
			String name,
			String description,
			boolean active,
			Instant createdAt,
			Instant updatedAt,
			List<BillerServiceResponse> services
	) {
	}

	public record PaymentEligibilityResponse(
			UUID billerId,
			String billerCode,
			UUID serviceId,
			String serviceCode,
			ServiceCategory serviceCategory,
			BigDecimal minAmount,
			BigDecimal maxAmount,
			boolean eligible
	) {
	}
}
