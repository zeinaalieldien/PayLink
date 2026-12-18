package com.paylink.paylink.reconciliation.service;

import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationSummaryResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReviewDiscrepancyRequest;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.SettlementFileUploadResponse;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Contract for uploading biller settlement CSV files, running idempotent reconciliation,
 * querying reports/discrepancies, and recording Support/Admin review notes.
 */
public interface ReconciliationService {

	SettlementFileUploadResponse uploadSettlementFile(
			String billerCode,
			LocalDate settlementDate,
			String fileName,
			byte[] fileBytes,
			UUID actorUserId
	);

	ReconciliationReportResponse runReconciliation(UUID fileId, UUID actorUserId);

	List<ReconciliationSummaryResponse> listReconciliationRuns(String billerCode);

	ReconciliationReportResponse getReconciliationReport(UUID reconciliationId);

	List<DiscrepancyResponse> getDiscrepancies(UUID reconciliationId, DiscrepancyType type);

	DiscrepancyResponse getDiscrepancy(UUID discrepancyId);

	DiscrepancyResponse reviewDiscrepancy(UUID discrepancyId, ReviewDiscrepancyRequest request, UUID actorUserId);
}
