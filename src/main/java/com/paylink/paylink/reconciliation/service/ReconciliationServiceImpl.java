package com.paylink.paylink.reconciliation.service;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationSummaryResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReviewDiscrepancyRequest;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.SettlementFileUploadResponse;
import com.paylink.paylink.reconciliation.entity.DiscrepancyResolutionStatus;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.entity.ReconciliationDiscrepancy;
import com.paylink.paylink.reconciliation.entity.ReconciliationRun;
import com.paylink.paylink.reconciliation.entity.ReconciliationStatus;
import com.paylink.paylink.reconciliation.entity.SettlementFile;
import com.paylink.paylink.reconciliation.entity.SettlementFileStatus;
import com.paylink.paylink.reconciliation.entity.SettlementRecord;
import com.paylink.paylink.reconciliation.entity.SettlementRecordStatus;
import com.paylink.paylink.reconciliation.repository.ReconciliationDiscrepancyRepository;
import com.paylink.paylink.reconciliation.repository.ReconciliationRunRepository;
import com.paylink.paylink.reconciliation.repository.SettlementFileRepository;
import com.paylink.paylink.reconciliation.repository.SettlementRecordRepository;
import com.paylink.paylink.reconciliation.service.SettlementCsvParser.ParsedSettlementRow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only financial reconciliation engine (FR-23).
 * Compares biller settlement records against PayLink payments without modifying wallet balances or payment statuses.
 */
@Service
public class ReconciliationServiceImpl implements ReconciliationService {

	private final BillerRepository billerRepository;
	private final PaymentRepository paymentRepository;
	private final SettlementFileRepository settlementFileRepository;
	private final SettlementRecordRepository settlementRecordRepository;
	private final ReconciliationRunRepository reconciliationRunRepository;
	private final ReconciliationDiscrepancyRepository discrepancyRepository;
	private final SettlementCsvParser csvParser;
	private final AuditService auditService;
	private final ZoneId appZone;
	private final Clock clock;
	private final ApplicationEventPublisher eventPublisher;

	@Autowired
	public ReconciliationServiceImpl(
			BillerRepository billerRepository,
			PaymentRepository paymentRepository,
			SettlementFileRepository settlementFileRepository,
			SettlementRecordRepository settlementRecordRepository,
			ReconciliationRunRepository reconciliationRunRepository,
			ReconciliationDiscrepancyRepository discrepancyRepository,
			SettlementCsvParser csvParser,
			AuditService auditService,
			@Value("${paylink.app.timezone:Africa/Cairo}") String timezone,
			@Autowired(required = false) ApplicationEventPublisher eventPublisher
	) {
		this(
				billerRepository,
				paymentRepository,
				settlementFileRepository,
				settlementRecordRepository,
				reconciliationRunRepository,
				discrepancyRepository,
				csvParser,
				auditService,
				ZoneId.of(timezone),
				Clock.systemUTC(),
				eventPublisher
		);
	}

	ReconciliationServiceImpl(
			BillerRepository billerRepository,
			PaymentRepository paymentRepository,
			SettlementFileRepository settlementFileRepository,
			SettlementRecordRepository settlementRecordRepository,
			ReconciliationRunRepository reconciliationRunRepository,
			ReconciliationDiscrepancyRepository discrepancyRepository,
			SettlementCsvParser csvParser,
			AuditService auditService,
			ZoneId appZone,
			Clock clock
	) {
		this(
				billerRepository,
				paymentRepository,
				settlementFileRepository,
				settlementRecordRepository,
				reconciliationRunRepository,
				discrepancyRepository,
				csvParser,
				auditService,
				appZone,
				clock,
				null
		);
	}

	ReconciliationServiceImpl(
			BillerRepository billerRepository,
			PaymentRepository paymentRepository,
			SettlementFileRepository settlementFileRepository,
			SettlementRecordRepository settlementRecordRepository,
			ReconciliationRunRepository reconciliationRunRepository,
			ReconciliationDiscrepancyRepository discrepancyRepository,
			SettlementCsvParser csvParser,
			AuditService auditService,
			ZoneId appZone,
			Clock clock,
			ApplicationEventPublisher eventPublisher
	) {
		this.billerRepository = billerRepository;
		this.paymentRepository = paymentRepository;
		this.settlementFileRepository = settlementFileRepository;
		this.settlementRecordRepository = settlementRecordRepository;
		this.reconciliationRunRepository = reconciliationRunRepository;
		this.discrepancyRepository = discrepancyRepository;
		this.csvParser = csvParser;
		this.auditService = auditService;
		this.appZone = appZone;
		this.clock = clock;
		this.eventPublisher = eventPublisher;
	}

	@Override
	@Transactional
	public SettlementFileUploadResponse uploadSettlementFile(
			String billerCode,
			LocalDate settlementDate,
			String fileName,
			byte[] fileBytes,
			UUID actorUserId
	) {
		if (billerCode == null || billerCode.isBlank()) {
			throw new InvalidOperationException("Biller code is required");
		}
		if (fileBytes == null || fileBytes.length == 0) {
			throw new InvalidOperationException("Settlement file content is required");
		}

		String normalizedBillerCode = billerCode.trim().toUpperCase(Locale.ROOT);
		Biller biller = billerRepository.findByCodeIgnoreCase(normalizedBillerCode)
				.orElseThrow(() -> new ResourceNotFoundException("Biller not found: " + normalizedBillerCode));

		String rawContent = new String(fileBytes, StandardCharsets.UTF_8);
		List<ParsedSettlementRow> parsedRows = csvParser.parse(rawContent);
		String fileHash = sha256Hex(rawContent.replace("\r\n", "\n"));
		String safeFileName = (fileName == null || fileName.isBlank())
				? normalizedBillerCode.toLowerCase(Locale.ROOT) + "-settlement.csv"
				: sanitizeFileName(fileName);

		Optional<SettlementFile> existing = settlementFileRepository
				.findByBillerCodeIgnoreCaseAndFileHash(normalizedBillerCode, fileHash);
		if (existing.isPresent()) {
			return toUploadResponse(existing.get(), true);
		}

		int validCount = (int) parsedRows.stream().filter(ParsedSettlementRow::valid).count();
		int invalidCount = parsedRows.size() - validCount;
		int duplicateCount = (int) parsedRows.stream().filter(ParsedSettlementRow::duplicateRecord).count();

		SettlementFile file = new SettlementFile();
		file.setBillerId(biller.getBillerId());
		file.setBillerCode(biller.getCode());
		file.setFileName(safeFileName);
		file.setFileHash(fileHash);
		file.setSettlementDate(settlementDate);
		file.setRawContent(rawContent);
		file.setTotalRecords(parsedRows.size());
		file.setValidRecords(validCount);
		file.setInvalidRecords(invalidCount);
		file.setDuplicateRecords(duplicateCount);
		file.setStatus(SettlementFileStatus.UPLOADED);
		file.setUploadedBy(actorUserId);
		file.setUploadedAt(nowMicros());

		SettlementFile savedFile;
		try {
			savedFile = settlementFileRepository.saveAndFlush(file);
		} catch (DataIntegrityViolationException ex) {
			SettlementFile winner = settlementFileRepository
					.findByBillerCodeIgnoreCaseAndFileHash(normalizedBillerCode, fileHash)
					.orElseThrow(() -> ex);
			return toUploadResponse(winner, true);
		}

		List<SettlementRecord> records = parsedRows.stream()
				.map(row -> toEntity(savedFile.getFileId(), row))
				.toList();
		if (!records.isEmpty()) {
			settlementRecordRepository.saveAll(records);
		}

		auditService.record(
				actorUserId,
				"SETTLEMENT_FILE_UPLOADED",
				"SETTLEMENT_FILE",
				savedFile.getFileId().toString(),
				"biller=" + savedFile.getBillerCode()
						+ ", file=" + savedFile.getFileName()
						+ ", records=" + savedFile.getTotalRecords()
						+ ", invalid=" + savedFile.getInvalidRecords()
		);

		if (eventPublisher != null) {
			eventPublisher.publishEvent(new SettlementReceivedEvent(
					UUID.randomUUID().toString(),
					savedFile.getFileId(),
					savedFile.getBillerId(),
					savedFile.getBillerCode(),
					savedFile.getFileName(),
					savedFile.getFileHash(),
					savedFile.getSettlementDate(),
					savedFile.getTotalRecords(),
					savedFile.getValidRecords(),
					savedFile.getInvalidRecords(),
					savedFile.getDuplicateRecords(),
					actorUserId,
					Instant.now(clock)
			));
		}

		return toUploadResponse(savedFile, false);
	}

	@Override
	@Transactional
	public ReconciliationReportResponse runReconciliation(UUID fileId, UUID actorUserId) {
		if (fileId == null) {
			throw new InvalidOperationException("Settlement file ID is required");
		}

		SettlementFile file = lockOrFindFile(fileId)
				.orElseThrow(() -> new ResourceNotFoundException("Settlement file not found: " + fileId));

		Optional<ReconciliationRun> existingRun = reconciliationRunRepository.findByFileId(file.getFileId());
		if (existingRun.isPresent()) {
			ReconciliationRun run = existingRun.get();
			List<ReconciliationDiscrepancy> existingDiscrepancies =
					discrepancyRepository.findByReconciliationIdOrderByCreatedAtAsc(run.getReconciliationId());
			return toReportResponse(run, existingDiscrepancies, true);
		}

		List<SettlementRecord> settlementRecords = settlementRecordRepository.findByFileIdOrderByRowNumberAsc(file.getFileId());
		List<Payment> scopePayments = loadPayLinkPaymentsForScope(file.getBillerId(), file.getSettlementDate());

		Map<String, Payment> scopePaymentsByRef = new LinkedHashMap<>();
		for (Payment p : scopePayments) {
			scopePaymentsByRef.put(p.getPaymentReference(), p);
		}

		ReconciliationRun run = new ReconciliationRun();
		run.setFileId(file.getFileId());
		run.setBillerId(file.getBillerId());
		run.setBillerCode(file.getBillerCode());
		run.setFileName(file.getFileName());
		run.setFileHash(file.getFileHash());
		run.setSettlementDate(file.getSettlementDate());
		run.setProcessedAt(nowMicros());
		run.setTriggeredBy(actorUserId);
		run.setTotalSettlementRecords(settlementRecords.size());
		run.setOverallStatus(ReconciliationStatus.MATCHED);
		ReconciliationRun savedRun = reconciliationRunRepository.saveAndFlush(run);

		List<ReconciliationDiscrepancy> discrepancies = new ArrayList<>();
		Set<String> seenSettlementRefs = new HashSet<>();

		int matched = 0;
		int missingPaylink = 0;
		int missingSettlement = 0;
		int amountMismatches = 0;
		int statusMismatches = 0;
		int duplicates = 0;
		int invalid = 0;

		for (SettlementRecord record : settlementRecords) {
			if (!record.isValid()) {
				invalid++;
				discrepancies.add(buildDiscrepancy(
						savedRun.getReconciliationId(),
						DiscrepancyType.INVALID_SETTLEMENT_RECORD,
						null,
						record.getPaymentReference(),
						record.getBillerTransactionRef(),
						null,
						record.getAmount(),
						null,
						record.getSettlementStatus() != null ? record.getSettlementStatus().name() : null,
						record.getCurrency(),
						"Row " + record.getRowNumber() + " rejected: " + record.getValidationError()
				));
				continue;
			}

			if (record.isDuplicateRecord()) {
				duplicates++;
				discrepancies.add(buildDiscrepancy(
						savedRun.getReconciliationId(),
						DiscrepancyType.DUPLICATE_SETTLEMENT_RECORD,
						null,
						record.getPaymentReference(),
						record.getBillerTransactionRef(),
						null,
						record.getAmount(),
						null,
						record.getSettlementStatus().name(),
						record.getCurrency(),
						"Duplicate settlement record at row " + record.getRowNumber()
								+ " for paymentReference=" + record.getPaymentReference()
				));
				continue;
			}

			seenSettlementRefs.add(record.getPaymentReference());

			Payment payment = scopePaymentsByRef.get(record.getPaymentReference());
			if (payment == null) {
				payment = paymentRepository.findByPaymentReference(record.getPaymentReference())
						.filter(p -> file.getBillerId().equals(p.getBillerId()))
						.orElse(null);
			}

			if (payment == null) {
				missingPaylink++;
				discrepancies.add(buildDiscrepancy(
						savedRun.getReconciliationId(),
						DiscrepancyType.MISSING_IN_PAYLINK,
						null,
						record.getPaymentReference(),
						record.getBillerTransactionRef(),
						null,
						record.getAmount(),
						null,
						record.getSettlementStatus().name(),
						record.getCurrency(),
						"Transaction present in settlement file (row " + record.getRowNumber()
								+ ") but missing in PayLink for biller " + file.getBillerCode()
				));
				continue;
			}

			boolean amountMatches = record.getAmount().compareTo(payment.getAmount()) == 0;
			boolean statusMatches = isStatusConsistent(payment.getStatus(), record.getSettlementStatus());

			if (!amountMatches) {
				amountMismatches++;
				discrepancies.add(buildDiscrepancy(
						savedRun.getReconciliationId(),
						DiscrepancyType.AMOUNT_MISMATCH,
						payment.getPaymentId(),
						payment.getPaymentReference(),
						record.getBillerTransactionRef(),
						payment.getAmount(),
						record.getAmount(),
						payment.getStatus().name(),
						record.getSettlementStatus().name(),
						record.getCurrency(),
						"Amount mismatch: PayLink principal=" + payment.getAmount()
								+ ", biller settled=" + record.getAmount()
				));
			}

			if (!statusMatches) {
				statusMismatches++;
				discrepancies.add(buildDiscrepancy(
						savedRun.getReconciliationId(),
						DiscrepancyType.STATUS_MISMATCH,
						payment.getPaymentId(),
						payment.getPaymentReference(),
						record.getBillerTransactionRef(),
						payment.getAmount(),
						record.getAmount(),
						payment.getStatus().name(),
						record.getSettlementStatus().name(),
						record.getCurrency(),
						"Status mismatch: PayLink status=" + payment.getStatus()
								+ ", settlement status=" + record.getSettlementStatus()
				));
			}

			if (amountMatches && statusMatches) {
				matched++;
			}
		}

		for (Payment payment : scopePayments) {
			if (isExpectedInSettlement(payment.getStatus()) && !seenSettlementRefs.contains(payment.getPaymentReference())) {
				missingSettlement++;
				discrepancies.add(buildDiscrepancy(
						savedRun.getReconciliationId(),
						DiscrepancyType.MISSING_IN_SETTLEMENT,
						payment.getPaymentId(),
						payment.getPaymentReference(),
						payment.getBillerReference(),
						payment.getAmount(),
						null,
						payment.getStatus().name(),
						null,
						null,
						"Payment in PayLink (status=" + payment.getStatus()
								+ ") is missing from biller settlement file"
				));
			}
		}

		if (!discrepancies.isEmpty()) {
			discrepancyRepository.saveAll(discrepancies);
		}

		savedRun.setMatchedCount(matched);
		savedRun.setMissingPaylinkCount(missingPaylink);
		savedRun.setMissingSettlementCount(missingSettlement);
		savedRun.setAmountMismatchCount(amountMismatches);
		savedRun.setStatusMismatchCount(statusMismatches);
		savedRun.setDuplicateRecordCount(duplicates);
		savedRun.setInvalidRecordCount(invalid);
		savedRun.setOverallStatus(determineOverallStatus(settlementRecords.size(), discrepancies.size()));
		reconciliationRunRepository.save(savedRun);

		file.setStatus(SettlementFileStatus.RECONCILED);
		settlementFileRepository.save(file);

		auditService.record(
				actorUserId,
				"RECONCILIATION_COMPLETED",
				"RECONCILIATION_RUN",
				savedRun.getReconciliationId().toString(),
				"biller=" + savedRun.getBillerCode()
						+ ", status=" + savedRun.getOverallStatus()
						+ ", matched=" + matched
						+ ", discrepancies=" + discrepancies.size()
		);

		return toReportResponse(savedRun, discrepancies, false);
	}

	@Override
	@Transactional(readOnly = true)
	public List<ReconciliationSummaryResponse> listReconciliationRuns(String billerCode) {
		List<ReconciliationRun> runs = (billerCode == null || billerCode.isBlank())
				? reconciliationRunRepository.findAllByOrderByProcessedAtDesc()
				: reconciliationRunRepository.findByBillerCodeIgnoreCaseOrderByProcessedAtDesc(billerCode.trim());
		return runs.stream().map(this::toSummaryResponse).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public ReconciliationReportResponse getReconciliationReport(UUID reconciliationId) {
		ReconciliationRun run = reconciliationRunRepository.findById(reconciliationId)
				.orElseThrow(() -> new ResourceNotFoundException("Reconciliation run not found: " + reconciliationId));
		List<ReconciliationDiscrepancy> discrepancies =
				discrepancyRepository.findByReconciliationIdOrderByCreatedAtAsc(reconciliationId);
		return toReportResponse(run, discrepancies, false);
	}

	@Override
	@Transactional(readOnly = true)
	public List<DiscrepancyResponse> getDiscrepancies(UUID reconciliationId, DiscrepancyType type) {
		if (!reconciliationRunRepository.existsById(reconciliationId)) {
			throw new ResourceNotFoundException("Reconciliation run not found: " + reconciliationId);
		}
		List<ReconciliationDiscrepancy> list = type == null
				? discrepancyRepository.findByReconciliationIdOrderByCreatedAtAsc(reconciliationId)
				: discrepancyRepository.findByReconciliationIdAndDiscrepancyTypeOrderByCreatedAtAsc(reconciliationId, type);
		return list.stream().map(this::toDiscrepancyResponse).toList();
	}

	@Override
	@Transactional(readOnly = true)
	public DiscrepancyResponse getDiscrepancy(UUID discrepancyId) {
		ReconciliationDiscrepancy discrepancy = discrepancyRepository.findById(discrepancyId)
				.orElseThrow(() -> new ResourceNotFoundException("Discrepancy not found: " + discrepancyId));
		return toDiscrepancyResponse(discrepancy);
	}

	@Override
	@Transactional
	public DiscrepancyResponse reviewDiscrepancy(
			UUID discrepancyId,
			ReviewDiscrepancyRequest request,
			UUID actorUserId
	) {
		if (request == null || request.resolutionStatus() == null) {
			throw new InvalidOperationException("Resolution status is required");
		}
		ReconciliationDiscrepancy discrepancy = discrepancyRepository.findById(discrepancyId)
				.orElseThrow(() -> new ResourceNotFoundException("Discrepancy not found: " + discrepancyId));
		discrepancy.setResolutionStatus(request.resolutionStatus());
		discrepancy.setResolutionNotes(request.resolutionNotes().trim());
		if (request.resolutionStatus() == DiscrepancyResolutionStatus.RESOLVED) {
			discrepancy.setResolvedBy(actorUserId);
			discrepancy.setResolvedAt(nowMicros());
		} else {
			discrepancy.setResolvedBy(null);
			discrepancy.setResolvedAt(null);
		}
		ReconciliationDiscrepancy saved = discrepancyRepository.save(discrepancy);

		auditService.record(
				actorUserId,
				"RECONCILIATION_DISCREPANCY_REVIEWED",
				"RECONCILIATION_DISCREPANCY",
				saved.getDiscrepancyId().toString(),
				"status=" + saved.getResolutionStatus() + ", notes=" + saved.getResolutionNotes()
		);
		return toDiscrepancyResponse(saved);
	}

	private List<Payment> loadPayLinkPaymentsForScope(UUID billerId, LocalDate settlementDate) {
		if (settlementDate == null) {
			return paymentRepository.findByBillerId(billerId);
		}
		Instant start = settlementDate.atStartOfDay(appZone).toInstant();
		Instant end = settlementDate.plusDays(1).atStartOfDay(appZone).toInstant().minusNanos(1);
		return paymentRepository.findByBillerIdAndCreatedAtBetween(billerId, start, end);
	}

	private Optional<SettlementFile> lockOrFindFile(UUID fileId) {
		Optional<SettlementFile> locked = settlementFileRepository.findByIdForUpdate(fileId);
		return locked.isPresent() ? locked : settlementFileRepository.findById(fileId);
	}

	static boolean isStatusConsistent(PaymentStatus paymentStatus, SettlementRecordStatus settledStatus) {
		if (paymentStatus == null || settledStatus == null) {
			return false;
		}
		return switch (settledStatus) {
			case COMPLETED -> paymentStatus == PaymentStatus.COMPLETED;
			case FAILED -> paymentStatus == PaymentStatus.FAILED || paymentStatus == PaymentStatus.REFUNDED;
			case PENDING -> paymentStatus == PaymentStatus.UNKNOWN || paymentStatus == PaymentStatus.SENT_TO_BILLER;
		};
	}

	static boolean isExpectedInSettlement(PaymentStatus paymentStatus) {
		return paymentStatus == PaymentStatus.COMPLETED || paymentStatus == PaymentStatus.UNKNOWN;
	}

	private static ReconciliationStatus determineOverallStatus(int totalRecords, int discrepancyCount) {
		if (discrepancyCount > 0) {
			return ReconciliationStatus.DISCREPANCIES_FOUND;
		}
		if (totalRecords == 0) {
			return ReconciliationStatus.EMPTY;
		}
		return ReconciliationStatus.MATCHED;
	}

	private SettlementRecord toEntity(UUID fileId, ParsedSettlementRow row) {
		SettlementRecord record = new SettlementRecord();
		record.setFileId(fileId);
		record.setRowNumber(row.rowNumber());
		record.setBillerTransactionRef(row.billerTransactionRef());
		record.setPaymentReference(row.paymentReference());
		record.setAmount(row.amount());
		record.setCurrency(row.currency());
		record.setSettlementStatus(row.settlementStatus());
		record.setTransactionDate(row.transactionDate());
		record.setRawLine(row.rawLine());
		record.setValid(row.valid());
		record.setDuplicateRecord(row.duplicateRecord());
		record.setValidationError(row.validationError());
		return record;
	}

	private ReconciliationDiscrepancy buildDiscrepancy(
			UUID reconciliationId,
			DiscrepancyType type,
			UUID paymentId,
			String paymentReference,
			String billerTxRef,
			java.math.BigDecimal expectedAmount,
			java.math.BigDecimal settledAmount,
			String expectedStatus,
			String settledStatus,
			String currency,
			String details
	) {
		ReconciliationDiscrepancy d = new ReconciliationDiscrepancy();
		d.setReconciliationId(reconciliationId);
		d.setDiscrepancyType(type);
		d.setPaymentId(paymentId);
		d.setPaymentReference(paymentReference);
		d.setBillerTransactionRef(billerTxRef);
		d.setExpectedAmount(expectedAmount);
		d.setSettledAmount(settledAmount);
		d.setExpectedStatus(expectedStatus);
		d.setSettledStatus(settledStatus);
		d.setCurrency(currency);
		d.setDetails(details.length() <= 500 ? details : details.substring(0, 500));
		d.setResolutionStatus(DiscrepancyResolutionStatus.OPEN);
		d.setCreatedAt(nowMicros());
		return d;
	}

	private SettlementFileUploadResponse toUploadResponse(SettlementFile f, boolean duplicateUpload) {
		return new SettlementFileUploadResponse(
				f.getFileId(),
				f.getBillerId(),
				f.getBillerCode(),
				f.getFileName(),
				f.getFileHash(),
				f.getSettlementDate(),
				f.getTotalRecords(),
				f.getValidRecords(),
				f.getInvalidRecords(),
				f.getDuplicateRecords(),
				f.getStatus(),
				duplicateUpload,
				f.getUploadedAt()
		);
	}

	private ReconciliationSummaryResponse toSummaryResponse(ReconciliationRun r) {
		return new ReconciliationSummaryResponse(
				r.getReconciliationId(),
				r.getFileId(),
				r.getBillerId(),
				r.getBillerCode(),
				r.getFileName(),
				r.getSettlementDate(),
				r.getProcessedAt(),
				r.getTotalSettlementRecords(),
				r.getMatchedCount(),
				r.getMissingPaylinkCount(),
				r.getMissingSettlementCount(),
				r.getAmountMismatchCount(),
				r.getStatusMismatchCount(),
				r.getDuplicateRecordCount(),
				r.getInvalidRecordCount(),
				r.getOverallStatus()
		);
	}

	private ReconciliationReportResponse toReportResponse(
			ReconciliationRun r,
			List<ReconciliationDiscrepancy> discrepancies,
			boolean idempotentReplay
	) {
		return new ReconciliationReportResponse(
				r.getReconciliationId(),
				r.getFileId(),
				r.getBillerId(),
				r.getBillerCode(),
				r.getFileName(),
				r.getSettlementDate(),
				r.getProcessedAt(),
				r.getTotalSettlementRecords(),
				r.getMatchedCount(),
				r.getMissingPaylinkCount(),
				r.getMissingSettlementCount(),
				r.getAmountMismatchCount(),
				r.getStatusMismatchCount(),
				r.getDuplicateRecordCount(),
				r.getInvalidRecordCount(),
				r.getOverallStatus(),
				idempotentReplay,
				discrepancies.stream().map(this::toDiscrepancyResponse).toList()
		);
	}

	private DiscrepancyResponse toDiscrepancyResponse(ReconciliationDiscrepancy d) {
		return new DiscrepancyResponse(
				d.getDiscrepancyId(),
				d.getReconciliationId(),
				d.getDiscrepancyType(),
				d.getPaymentId(),
				d.getPaymentReference(),
				d.getBillerTransactionRef(),
				d.getExpectedAmount(),
				d.getSettledAmount(),
				d.getExpectedStatus(),
				d.getSettledStatus(),
				d.getCurrency(),
				d.getDetails(),
				d.getResolutionStatus(),
				d.getResolutionNotes(),
				d.getResolvedBy(),
				d.getResolvedAt(),
				d.getCreatedAt()
		);
	}

	private Instant nowMicros() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

	private static String sha256Hex(String input) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable", ex);
		}
	}

	private static String sanitizeFileName(String raw) {
		String trimmed = raw.trim().replace('\\', '/');
		int slash = trimmed.lastIndexOf('/');
		String base = slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
		if (base.isBlank()) {
			return "settlement.csv";
		}
		return base.length() <= 255 ? base : base.substring(0, 255);
	}
}
