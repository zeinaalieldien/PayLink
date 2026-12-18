package com.paylink.paylink.payment;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.entity.BillerServiceOffering;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import com.paylink.paylink.payment.service.PaymentCreationResult;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class PaymentLifecycleIntegrationTest {

	@Autowired
	private PaymentLifecycleService paymentLifecycleService;
	@Autowired
	private WalletService walletService;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private BillerRepository billerRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;

	@Test
	void endToEndCompletedAndUnknownToFailedRefundWithRealWalletBalances() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createCustomer("pay-it-" + suffix);
		Biller electroCo = billerRepository.findByCodeIgnoreCase("ELECTROCO").orElseThrow();
		BillerServiceOffering svc = electroCo.getServices().get(0);

		walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("500.00"), "TOPUP-" + suffix),
				"it-topup-" + suffix
		);

		// 1. Completed lifecycle: INITIATED -> FUNDS_HELD -> SENT_TO_BILLER -> COMPLETED
		PaymentCreationResult result1 = paymentLifecycleService.createPayment(
				customer.getUserId(),
				electroCo.getBillerId(),
				svc.getServiceId(),
				new BigDecimal("100.00"),
				new BigDecimal("2.50"),
				"it-pay-1-" + suffix, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
		Payment p1 = result1.payment();
                assertThat(result1.created()).isTrue();
                assertThat(p1.getStatus()).isEqualTo(PaymentStatus.INITIATED);

		p1 = paymentLifecycleService.holdFunds(p1.getPaymentId(), customer.getUserId());
		assertThat(p1.getStatus()).isEqualTo(PaymentStatus.FUNDS_HELD);
		WalletBalanceResponse afterHold = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterHold.availableBalance()).isEqualByComparingTo("397.50");
		assertThat(afterHold.heldBalance()).isEqualByComparingTo("102.50");

		p1 = paymentLifecycleService.markSentToBiller(p1.getPaymentId(), customer.getUserId(), "BILLER-REF-1");
		p1 = paymentLifecycleService.markCompleted(p1.getPaymentId(), customer.getUserId(), "BILLER-REF-1");
		// Duplicate completion does not re-settle
		p1 = paymentLifecycleService.markCompleted(p1.getPaymentId(), customer.getUserId(), "BILLER-REF-1");
		assertThat(p1.getStatus()).isEqualTo(PaymentStatus.COMPLETED);

		WalletBalanceResponse afterSettle = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterSettle.availableBalance()).isEqualByComparingTo("397.50");
		assertThat(afterSettle.heldBalance()).isEqualByComparingTo("0.00");

		// 2. Timeout -> UNKNOWN retains hold -> FAILED -> release hold -> REFUNDED
		PaymentCreationResult result2 = paymentLifecycleService.createPayment(
				customer.getUserId(),
				electroCo.getBillerId(),
				svc.getServiceId(),
				new BigDecimal("50.00"),
				new BigDecimal("2.50"),
				"it-pay-2-" + suffix, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
		);
                Payment p2 = result2.payment();
                assertThat(result2.created()).isTrue();
		p2 = paymentLifecycleService.holdFunds(p2.getPaymentId(), customer.getUserId());
		p2 = paymentLifecycleService.markSentToBiller(p2.getPaymentId(), customer.getUserId(), "BILLER-REF-2");
		p2 = paymentLifecycleService.markUnknown(p2.getPaymentId(), customer.getUserId(), "10s timeout",
				Instant.now().plusSeconds(60));

		assertThat(p2.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
		assertThat(p2.isFundsHeld()).isTrue();
		WalletBalanceResponse whileUnknown = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(whileUnknown.availableBalance()).isEqualByComparingTo("345.00");
		assertThat(whileUnknown.heldBalance()).isEqualByComparingTo("52.50");

		UUID p2Id = p2.getPaymentId();
		assertThatThrownBy(() -> paymentLifecycleService.refundFailedPayment(p2Id, customer.getUserId(), "Premature"))
				.isInstanceOf(InvalidPaymentTransitionException.class);

		p2 = paymentLifecycleService.markFailed(p2.getPaymentId(), customer.getUserId(), "Confirmed unpaid");
		p2 = paymentLifecycleService.refundFailedPayment(p2.getPaymentId(), customer.getUserId(), "Confirmed unpaid");
		assertThat(p2.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(p2.isFundsHeld()).isFalse();

		WalletBalanceResponse afterRelease = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterRelease.availableBalance()).isEqualByComparingTo("397.50");
		assertThat(afterRelease.heldBalance()).isEqualByComparingTo("0.00");
		assertThat(paymentLifecycleService.getStatusHistory(p2.getPaymentId())).hasSize(6);
	}

	private User createCustomer(String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("019" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash(passwordEncoder.encode("secret123"));
		u.setRole(Role.CUSTOMER);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(VerificationLevel.VERIFIED);
		return userRepository.saveAndFlush(u);
	}
}
