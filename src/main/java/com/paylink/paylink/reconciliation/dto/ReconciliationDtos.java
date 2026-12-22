package com.paylink.paylink.reconciliation.dto;

import com.paylink.paylink.reconciliation.entity.DiscrepancyResolutionStatus;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.entity.ReconciliationStatus;
import com.paylink.paylink.reconciliation.entity.SettlementFileStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Request and response DTOs for settlement file upload, reconciliation reports, and discrepancy review.
 */
public final class ReconciliationDtos {

	private ReconciliationDtos() {
	}

	public record SettlementFileUploadResponse(
			UUID fileId,
			UUID billerId,
			String billerCode,
			String fileName,
			String fileHash,
			LocalDate settlementDate,
			int totalRecords,
			int validRecords,
			int invalidRecords,
			int duplicateRecords,
			SettlementFileStatus status,
			boolean duplicateUpload,
			Instant uploadedAt
	) {
	}

	public record DiscrepancyResponse(
			UUID discrepancyId,
			UUID reconciliationId,
			DiscrepancyType discrepancyType,
			UUID paymentId,
			String paymentReference,
			String billerTransactionRef,
			BigDecimal expectedAmount,
			BigDecimal settledAmount,
			String expectedStatus,
			String settledStatus,
			String currency,
			String details,
			DiscrepancyResolutionStatus resolutionStatus,
			String resolutionNotes,
			UUID resolvedBy,
			Instant resolvedAt,
			Instant createdAt
	) {
	}

	public record ReconciliationSummaryResponse(
			UUID reconciliationId,
			UUID fileId,
			UUID billerId,
			String billerCode,
			String fileName,
			LocalDate settlementDate,
			Instant processedAt,
			int totalSettlementRecords,
			int matchedTransactions,
			int missingPaylinkTransactions,
			int missingSettlementTransactions,
			int amountMismatches,
			int statusMismatches,
			int duplicateRecords,
			int invalidRecords,
			ReconciliationStatus overallStatus
	) {
	}

	public record ReconciliationReportResponse(
			UUID reconciliationId,
			UUID fileId,
			UUID billerId,
			String billerCode,
			String fileName,
			LocalDate settlementDate,
			Instant processedAt,
			int totalSettlementRecords,
			int matchedTransactions,
			int missingPaylinkTransactions,
			int missingSettlementTransactions,
			int amountMismatches,
			int statusMismatches,
			int duplicateRecords,
			int invalidRecords,
			ReconciliationStatus overallStatus,
			boolean idempotentReplay,
			List<DiscrepancyResponse> discrepancies
	) {
	}

	public record ReviewDiscrepancyRequest(
			@NotNull(message = "Resolution status is required")
			DiscrepancyResolutionStatus resolutionStatus,
			@NotBlank(message = "Resolution notes are required")
			@Size(max = 500, message = "Resolution notes must not exceed 500 characters")
			String resolutionNotes
	) {
	}
}
