package com.paylink.paylink.reconciliation;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.entity.BillerServiceOffering;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReviewDiscrepancyRequest;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.SettlementFileUploadResponse;
import com.paylink.paylink.reconciliation.entity.DiscrepancyResolutionStatus;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.entity.ReconciliationStatus;
import com.paylink.paylink.reconciliation.service.ReconciliationService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MySQL + Flyway (V14__reconciliation.sql) integration test verifying settlement persistence,
 * discrepancy detection, idempotent replay, and strict wallet/payment non-mutation safety rules.
 */
@SpringBootTest
@Transactional
class ReconciliationIntegrationTest {

	@Autowired
	private ReconciliationService reconciliationService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private BillerRepository billerRepository;

	@Autowired
	private WalletService walletService;

	@Autowired
	private PaymentLifecycleService paymentLifecycleService;

	@Autowired
	private PaymentRepository paymentRepository;

	@Test
	void endToEndReconciliationInMySqlDetectsDiscrepanciesIdempotentlyWithoutTouchingWalletOrPaymentStatus() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createUser("rec-cust-" + suffix, Role.CUSTOMER);
		User admin = createUser("rec-adm-" + suffix, Role.ADMIN);
		User support = createUser("rec-sup-" + suffix, Role.SUPPORT);

		walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("500.00"), "TOP-" + suffix),
				"rec-top-" + suffix
		);

		Biller electroCo = billerRepository.findByCodeIgnoreCase("ELECTROCO").orElseThrow();
		BillerServiceOffering svc = electroCo.getServices().getFirst();

		// Payment 1: COMPLETED 100.00 (matches settlement)
		Payment pMatched = paymentLifecycleService.createPayment(
				customer.getUserId(), electroCo.getBillerId(), svc.getServiceId(),
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"rec-p1-" + suffix, "a".repeat(64)
		).payment();
		pMatched = paymentLifecycleService.holdFunds(pMatched.getPaymentId(), customer.getUserId());
		pMatched = paymentLifecycleService.markSentToBiller(pMatched.getPaymentId(), customer.getUserId(), "ELC-1-" + suffix);
		pMatched = paymentLifecycleService.markCompleted(pMatched.getPaymentId(), customer.getUserId(), "ELC-1-" + suffix);

		// Payment 2: UNKNOWN 80.00 (settlement claims COMPLETED -> STATUS_MISMATCH, must NOT auto-complete or refund)
		Payment pUnknown = paymentLifecycleService.createPayment(
				customer.getUserId(), electroCo.getBillerId(), svc.getServiceId(),
				new BigDecimal("80.00"), new BigDecimal("2.50"),
				"rec-p2-" + suffix, "b".repeat(64)
		).payment();
		pUnknown = paymentLifecycleService.holdFunds(pUnknown.getPaymentId(), customer.getUserId());
		pUnknown = paymentLifecycleService.markSentToBiller(pUnknown.getPaymentId(), customer.getUserId(), "ELC-2-" + suffix);
		pUnknown = paymentLifecycleService.markUnknown(pUnknown.getPaymentId(), customer.getUserId(), "Timeout",
				Instant.now().plusSeconds(60));

		WalletBalanceResponse beforeRec = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);

		String csv = """
				biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
				ELC-1-%s,%s,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				ELC-2-%s,%s,80.00,EGP,COMPLETED,2026-12-18T10:05:00Z
				ELC-3-%s,PAY-UNKNOWN-BILLER-%s,45.00,EGP,COMPLETED,2026-12-18T10:10:00Z
				""".formatted(
				suffix, pMatched.getPaymentReference(),
				suffix, pUnknown.getPaymentReference(),
				suffix, suffix
		);

		SettlementFileUploadResponse upload = reconciliationService.uploadSettlementFile(
				"ELECTROCO", null, "electroco-" + suffix + ".csv",
				csv.getBytes(StandardCharsets.UTF_8), admin.getUserId()
		);
		assertThat(upload.duplicateUpload()).isFalse();

		ReconciliationReportResponse report = reconciliationService.runReconciliation(upload.fileId(), admin.getUserId());
		assertThat(report.overallStatus()).isEqualTo(ReconciliationStatus.DISCREPANCIES_FOUND);
		assertThat(report.matchedTransactions()).isGreaterThanOrEqualTo(1);
		assertThat(report.statusMismatches()).isEqualTo(1);
		assertThat(report.missingPaylinkTransactions()).isEqualTo(1);
		assertThat(report.discrepancies())
				.extracting(DiscrepancyResponse::discrepancyType)
				.contains(DiscrepancyType.STATUS_MISMATCH, DiscrepancyType.MISSING_IN_PAYLINK);

		// Re-running same file is idempotent
		ReconciliationReportResponse replay = reconciliationService.runReconciliation(upload.fileId(), admin.getUserId());
		assertThat(replay.idempotentReplay()).isTrue();
		assertThat(replay.reconciliationId()).isEqualTo(report.reconciliationId());

		// Support reviews discrepancy
		DiscrepancyResponse statusMismatchDisc = report.discrepancies().stream()
				.filter(d -> d.discrepancyType() == DiscrepancyType.STATUS_MISMATCH)
				.findFirst()
				.orElseThrow();
		DiscrepancyResponse reviewed = reconciliationService.reviewDiscrepancy(
				statusMismatchDisc.discrepancyId(),
				new ReviewDiscrepancyRequest(DiscrepancyResolutionStatus.UNDER_REVIEW, "Checking biller receipt"),
				support.getUserId()
		);
		assertThat(reviewed.resolutionStatus()).isEqualTo(DiscrepancyResolutionStatus.UNDER_REVIEW);

		// Financial safety check: wallet balances & payment status remain untouched
		WalletBalanceResponse afterRec = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterRec.availableBalance()).isEqualByComparingTo(beforeRec.availableBalance());
		assertThat(afterRec.heldBalance()).isEqualByComparingTo(beforeRec.heldBalance());
		assertThat(paymentRepository.findById(pUnknown.getPaymentId()).orElseThrow().getStatus())
				.isEqualTo(PaymentStatus.UNKNOWN);
	}

	private User createUser(String prefix, Role role) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("014" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash("encoded");
		u.setRole(role);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(VerificationLevel.VERIFIED);
		return userRepository.saveAndFlush(u);
	}
}
