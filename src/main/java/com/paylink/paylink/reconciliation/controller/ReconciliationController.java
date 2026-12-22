package com.paylink.paylink.reconciliation.controller;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationSummaryResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReviewDiscrepancyRequest;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.SettlementFileUploadResponse;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.service.ReconciliationService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for biller settlement CSV upload, reconciliation execution, reports,
 * and Support/Admin discrepancy review (FR-23).
 */
@RestController
@RequestMapping("/api/reconciliations")
public class ReconciliationController {

	private final ReconciliationService reconciliationService;
	private final CurrentActorProvider currentActorProvider;

	public ReconciliationController(
			ReconciliationService reconciliationService,
			CurrentActorProvider currentActorProvider
	) {
		this.reconciliationService = reconciliationService;
		this.currentActorProvider = currentActorProvider;
	}

	@PostMapping(value = "/settlement-files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<SettlementFileUploadResponse> uploadSettlementFile(
			@RequestParam String billerCode,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate settlementDate,
			@RequestPart("file") MultipartFile file
	) {
		if (file == null || file.isEmpty()) {
			throw new InvalidOperationException("Settlement CSV file is required");
		}
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		try {
			SettlementFileUploadResponse response = reconciliationService.uploadSettlementFile(
					billerCode,
					settlementDate,
					file.getOriginalFilename(),
					file.getBytes(),
					actorId
			);
			HttpStatus status = response.duplicateUpload() ? HttpStatus.OK : HttpStatus.CREATED;
			return ResponseEntity.status(status).body(response);
		} catch (IOException ex) {
			throw new InvalidOperationException("Unable to read uploaded settlement file");
		}
	}

	@PostMapping("/files/{fileId}/run")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<ReconciliationReportResponse> runReconciliation(@PathVariable UUID fileId) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		ReconciliationReportResponse report = reconciliationService.runReconciliation(fileId, actorId);
		HttpStatus status = report.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
		return ResponseEntity.status(status).body(report);
	}

	@GetMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<List<ReconciliationSummaryResponse>> listReconciliations(
			@RequestParam(required = false) String billerCode
	) {
		return ResponseEntity.ok(reconciliationService.listReconciliationRuns(billerCode));
	}

	@GetMapping("/{reconciliationId}")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<ReconciliationReportResponse> getReconciliationReport(@PathVariable UUID reconciliationId) {
		return ResponseEntity.ok(reconciliationService.getReconciliationReport(reconciliationId));
	}

	@GetMapping("/{reconciliationId}/discrepancies")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<List<DiscrepancyResponse>> getDiscrepancies(
			@PathVariable UUID reconciliationId,
			@RequestParam(required = false) DiscrepancyType type
	) {
		return ResponseEntity.ok(reconciliationService.getDiscrepancies(reconciliationId, type));
	}

	@GetMapping("/discrepancies/{discrepancyId}")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<DiscrepancyResponse> getDiscrepancy(@PathVariable UUID discrepancyId) {
		return ResponseEntity.ok(reconciliationService.getDiscrepancy(discrepancyId));
	}

	@PostMapping("/discrepancies/{discrepancyId}/review")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
	public ResponseEntity<DiscrepancyResponse> reviewDiscrepancy(
			@PathVariable UUID discrepancyId,
			@Valid @RequestBody ReviewDiscrepancyRequest request
	) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(reconciliationService.reviewDiscrepancy(discrepancyId, request, actorId));
	}
}
