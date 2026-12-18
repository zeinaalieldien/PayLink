package com.paylink.paylink.reconciliation.service;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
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
import com.paylink.paylink.reconciliation.repository.ReconciliationDiscrepancyRepository;
import com.paylink.paylink.reconciliation.repository.ReconciliationRunRepository;
import com.paylink.paylink.reconciliation.repository.SettlementFileRepository;
import com.paylink.paylink.reconciliation.repository.SettlementRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceImplTest {

	@Mock
	private BillerRepository billerRepository;
	@Mock
	private PaymentRepository paymentRepository;
	@Mock
	private SettlementFileRepository settlementFileRepository;
	@Mock
	private SettlementRecordRepository settlementRecordRepository;
	@Mock
	private ReconciliationRunRepository reconciliationRunRepository;
	@Mock
	private ReconciliationDiscrepancyRepository discrepancyRepository;
	@Mock
	private AuditService auditService;

	private ReconciliationServiceImpl service;
	private Biller electroCo;

	private final Map<UUID, SettlementFile> fileStore = new ConcurrentHashMap<>();
	private final Map<UUID, List<SettlementRecord>> recordStore = new ConcurrentHashMap<>();
	private final Map<UUID, ReconciliationRun> runStore = new ConcurrentHashMap<>();
	private final Map<UUID, ReconciliationDiscrepancy> discrepancyStore = new ConcurrentHashMap<>();

	private static final Instant FIXED_NOW = Instant.parse("2026-12-18T14:00:00Z");

	@BeforeEach
	void setUp() {
		fileStore.clear();
		recordStore.clear();
		runStore.clear();
		discrepancyStore.clear();

		electroCo = new Biller();
		electroCo.setBillerId(UUID.randomUUID());
		electroCo.setCode("ELECTROCO");
		electroCo.setName("ElectroCo");

		lenient().when(billerRepository.findByCodeIgnoreCase("ELECTROCO")).thenReturn(Optional.of(electroCo));
		lenient().when(settlementFileRepository.findByBillerCodeIgnoreCaseAndFileHash(any(), any()))
				.thenAnswer(inv -> {
					String code = inv.getArgument(0);
					String hash = inv.getArgument(1);
					return fileStore.values().stream()
							.filter(f -> f.getBillerCode().equalsIgnoreCase(code) && f.getFileHash().equals(hash))
							.findFirst();
				});
		lenient().when(settlementFileRepository.saveAndFlush(any(SettlementFile.class))).thenAnswer(inv -> saveFile(inv.getArgument(0)));
		lenient().when(settlementFileRepository.save(any(SettlementFile.class))).thenAnswer(inv -> saveFile(inv.getArgument(0)));
		lenient().when(settlementFileRepository.findByIdForUpdate(any())).thenAnswer(inv -> Optional.ofNullable(fileStore.get(inv.getArgument(0))));
		lenient().when(settlementFileRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(fileStore.get(inv.getArgument(0))));

		lenient().when(settlementRecordRepository.saveAll(anyList())).thenAnswer(inv -> {
			List<SettlementRecord> list = inv.getArgument(0);
			for (SettlementRecord r : list) {
				if (r.getRecordId() == null) {
					r.setRecordId(UUID.randomUUID());
				}
				recordStore.computeIfAbsent(r.getFileId(), k -> new ArrayList<>()).add(r);
			}
			return list;
		});
		lenient().when(settlementRecordRepository.findByFileIdOrderByRowNumberAsc(any()))
				.thenAnswer(inv -> List.copyOf(recordStore.getOrDefault(inv.getArgument(0), List.of())));

		lenient().when(reconciliationRunRepository.saveAndFlush(any(ReconciliationRun.class))).thenAnswer(inv -> saveRun(inv.getArgument(0)));
		lenient().when(reconciliationRunRepository.save(any(ReconciliationRun.class))).thenAnswer(inv -> saveRun(inv.getArgument(0)));
		lenient().when(reconciliationRunRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(runStore.get(inv.getArgument(0))));
		lenient().when(reconciliationRunRepository.existsById(any())).thenAnswer(inv -> runStore.containsKey(inv.getArgument(0)));
		lenient().when(reconciliationRunRepository.findByFileId(any())).thenAnswer(inv -> {
			UUID fileId = inv.getArgument(0);
			return runStore.values().stream().filter(r -> r.getFileId().equals(fileId)).findFirst();
		});

		lenient().when(discrepancyRepository.saveAll(anyList())).thenAnswer(inv -> {
			List<ReconciliationDiscrepancy> list = inv.getArgument(0);
			for (ReconciliationDiscrepancy d : list) {
				if (d.getDiscrepancyId() == null) {
					d.setDiscrepancyId(UUID.randomUUID());
				}
				discrepancyStore.put(d.getDiscrepancyId(), d);
			}
			return list;
		});
		lenient().when(discrepancyRepository.save(any(ReconciliationDiscrepancy.class))).thenAnswer(inv -> {
			ReconciliationDiscrepancy d = inv.getArgument(0);
			if (d.getDiscrepancyId() == null) {
				d.setDiscrepancyId(UUID.randomUUID());
			}
			discrepancyStore.put(d.getDiscrepancyId(), d);
			return d;
		});
		lenient().when(discrepancyRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(discrepancyStore.get(inv.getArgument(0))));
		lenient().when(discrepancyRepository.findByReconciliationIdOrderByCreatedAtAsc(any())).thenAnswer(inv -> {
			UUID runId = inv.getArgument(0);
			return discrepancyStore.values().stream().filter(d -> d.getReconciliationId().equals(runId)).toList();
		});

		service = new ReconciliationServiceImpl(
				billerRepository,
				paymentRepository,
				settlementFileRepository,
				settlementRecordRepository,
				reconciliationRunRepository,
				discrepancyRepository,
				new SettlementCsvParser("EGP", "Africa/Cairo"),
				auditService,
				ZoneId.of("Africa/Cairo"),
				Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
		);
	}

	private SettlementFile saveFile(SettlementFile f) {
		if (f.getFileId() == null) {
			f.setFileId(UUID.randomUUID());
		}
		fileStore.put(f.getFileId(), f);
		return f;
	}

	private ReconciliationRun saveRun(ReconciliationRun r) {
		if (r.getReconciliationId() == null) {
			r.setReconciliationId(UUID.randomUUID());
		}
		runStore.put(r.getReconciliationId(), r);
		return r;
	}

	@Test
	void fullyMatchingSettlementFileProducesMatchedReportAndZeroDiscrepancies() {
		Payment p1 = completedPayment("PAY-1", "100.00");
		Payment p2 = refundedAfterFailurePayment("PAY-2", "50.00");
		when(paymentRepository.findByBillerIdAndCreatedAtBetween(eq(electroCo.getBillerId()), any(), any()))
				.thenReturn(List.of(p1, p2));

		String csv = """
				biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
				ELC-1,PAY-1,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				ELC-2,PAY-2,50.00,EGP,FAILED,2026-12-18T10:05:00Z
				""";

		UUID adminId = UUID.randomUUID();
		SettlementFileUploadResponse upload = service.uploadSettlementFile(
				"ELECTROCO", LocalDate.of(2026, 12, 18), "electroco-2026-12-18.csv",
				csv.getBytes(StandardCharsets.UTF_8), adminId
		);
		assertThat(upload.duplicateUpload()).isFalse();
		assertThat(upload.totalRecords()).isEqualTo(2);

		ReconciliationReportResponse report = service.runReconciliation(upload.fileId(), adminId);
		assertThat(report.overallStatus()).isEqualTo(ReconciliationStatus.MATCHED);
		assertThat(report.totalSettlementRecords()).isEqualTo(2);
		assertThat(report.matchedTransactions()).isEqualTo(2);
		assertThat(report.discrepancies()).isEmpty();
		assertThat(fileStore.get(upload.fileId()).getStatus()).isEqualTo(SettlementFileStatus.RECONCILED);
	}

	@Test
	void detectsMissingInPaylinkMissingInSettlementAmountStatusDuplicateAndInvalidRecords() {
		Payment matched = completedPayment("PAY-OK", "100.00");
		Payment amountMismatch = completedPayment("PAY-AMT", "200.00");
		Payment statusMismatch = unknownPayment("PAY-STS", "75.00");
		Payment missingInSettlement = completedPayment("PAY-MISS-SET", "120.00");

		when(paymentRepository.findByBillerId(electroCo.getBillerId()))
				.thenReturn(List.of(matched, amountMismatch, statusMismatch, missingInSettlement));

		String csv = """
				biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
				ELC-1,PAY-OK,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				ELC-2,PAY-AMT,190.00,EGP,COMPLETED,2026-12-18T10:05:00Z
				ELC-3,PAY-STS,75.00,EGP,COMPLETED,2026-12-18T10:10:00Z
				ELC-4,PAY-ONLY-BILLER,80.00,EGP,COMPLETED,2026-12-18T10:15:00Z
				ELC-1,PAY-OK,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				,PAY-BAD,bad,EGP,COMPLETED,2026-12-18T10:20:00Z
				""";

		UUID adminId = UUID.randomUUID();
		SettlementFileUploadResponse upload = service.uploadSettlementFile(
				"ELECTROCO", null, "mixed.csv", csv.getBytes(StandardCharsets.UTF_8), adminId
		);
		ReconciliationReportResponse report = service.runReconciliation(upload.fileId(), adminId);

		assertThat(report.overallStatus()).isEqualTo(ReconciliationStatus.DISCREPANCIES_FOUND);
		assertThat(report.totalSettlementRecords()).isEqualTo(6);
		assertThat(report.matchedTransactions()).isEqualTo(1);
		assertThat(report.amountMismatches()).isEqualTo(1);
		assertThat(report.statusMismatches()).isEqualTo(1);
		assertThat(report.missingPaylinkTransactions()).isEqualTo(1);
		assertThat(report.missingSettlementTransactions()).isEqualTo(1);
		assertThat(report.duplicateRecords()).isEqualTo(1);
		assertThat(report.invalidRecords()).isEqualTo(1);
		assertThat(report.discrepancies()).extracting(DiscrepancyResponse::discrepancyType).containsExactlyInAnyOrder(
				DiscrepancyType.AMOUNT_MISMATCH,
				DiscrepancyType.STATUS_MISMATCH,
				DiscrepancyType.MISSING_IN_PAYLINK,
				DiscrepancyType.MISSING_IN_SETTLEMENT,
				DiscrepancyType.DUPLICATE_SETTLEMENT_RECORD,
				DiscrepancyType.INVALID_SETTLEMENT_RECORD
		);

		// Safety invariant: UNKNOWN payment status was NOT auto-marked COMPLETED
		assertThat(statusMismatch.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);

		// Support review workflow
		UUID discId = report.discrepancies().getFirst().discrepancyId();
		UUID supportId = UUID.randomUUID();
		DiscrepancyResponse reviewed = service.reviewDiscrepancy(
				discId,
				new ReviewDiscrepancyRequest(DiscrepancyResolutionStatus.RESOLVED, "Verified with ElectroCo ops"),
				supportId
		);
		assertThat(reviewed.resolutionStatus()).isEqualTo(DiscrepancyResolutionStatus.RESOLVED);
		assertThat(reviewed.resolvedBy()).isEqualTo(supportId);
		verify(auditService).record(eq(supportId), eq("RECONCILIATION_DISCREPANCY_REVIEWED"),
				eq("RECONCILIATION_DISCREPANCY"), eq(discId.toString()), any());
	}

	@Test
	void reprocessingSameFileIsIdempotentAndEmptySettlementFileIsHandled() {
		String csv = """
				biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
				ELC-1,PAY-1,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				""";
		when(paymentRepository.findByBillerId(electroCo.getBillerId()))
				.thenReturn(List.of(completedPayment("PAY-1", "100.00")));

		UUID adminId = UUID.randomUUID();
		SettlementFileUploadResponse upload1 = service.uploadSettlementFile(
				"ELECTROCO", null, "idem.csv", csv.getBytes(StandardCharsets.UTF_8), adminId
		);
		SettlementFileUploadResponse upload2 = service.uploadSettlementFile(
				"ELECTROCO", null, "idem.csv", csv.getBytes(StandardCharsets.UTF_8), adminId
		);
		assertThat(upload2.duplicateUpload()).isTrue();
		assertThat(upload2.fileId()).isEqualTo(upload1.fileId());

		ReconciliationReportResponse run1 = service.runReconciliation(upload1.fileId(), adminId);
		ReconciliationReportResponse run2 = service.runReconciliation(upload1.fileId(), adminId);
		assertThat(run1.idempotentReplay()).isFalse();
		assertThat(run2.idempotentReplay()).isTrue();
		assertThat(run2.reconciliationId()).isEqualTo(run1.reconciliationId());

		// Empty header-only file with no PayLink payments -> EMPTY status
		when(paymentRepository.findByBillerId(electroCo.getBillerId())).thenReturn(List.of());
		String emptyCsv = "biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date\n";
		SettlementFileUploadResponse emptyUpload = service.uploadSettlementFile(
				"ELECTROCO", null, "empty.csv", emptyCsv.getBytes(StandardCharsets.UTF_8), adminId
		);
		ReconciliationReportResponse emptyReport = service.runReconciliation(emptyUpload.fileId(), adminId);
		assertThat(emptyReport.overallStatus()).isEqualTo(ReconciliationStatus.EMPTY);
		assertThat(emptyReport.totalSettlementRecords()).isZero();
	}

	private Payment completedPayment(String reference, String amount) {
		Payment p = Payment.create(
				UUID.randomUUID(), electroCo.getBillerId(), UUID.randomUUID(),
				new BigDecimal(amount), new BigDecimal("2.50"),
				"idem-" + reference, "a".repeat(64)
		);
		p.setPaymentId(UUID.randomUUID());
		p.setPaymentReference(reference);
		p.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		p.markSentToBiller("EXT-" + reference);
		p.markCompleted(UUID.randomUUID(), "EXT-" + reference);
		return p;
	}

	private Payment unknownPayment(String reference, String amount) {
		Payment p = Payment.create(
				UUID.randomUUID(), electroCo.getBillerId(), UUID.randomUUID(),
				new BigDecimal(amount), new BigDecimal("2.50"),
				"idem-" + reference, "a".repeat(64)
		);
		p.setPaymentId(UUID.randomUUID());
		p.setPaymentReference(reference);
		p.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		p.markSentToBiller("EXT-" + reference);
		p.markUnknown("Timeout", Instant.now().plusSeconds(60));
		return p;
	}

	private Payment refundedAfterFailurePayment(String reference, String amount) {
		Payment p = Payment.create(
				UUID.randomUUID(), electroCo.getBillerId(), UUID.randomUUID(),
				new BigDecimal(amount), new BigDecimal("2.50"),
				"idem-" + reference, "a".repeat(64)
		);
		p.setPaymentId(UUID.randomUUID());
		p.setPaymentReference(reference);
		p.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());
		p.markSentToBiller("EXT-" + reference);
		p.markFailed("Rejected");
		p.markRefundedAfterHoldRelease(UUID.randomUUID());
		return p;
	}
}
