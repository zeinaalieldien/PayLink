package com.paylink.paylink.notifications.event;

import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.biller.dto.BillerDtos.PaymentEligibilityResponse;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.biller.service.BillerCatalogService;
import com.paylink.paylink.common.idempotency.IdempotencyService;
import com.paylink.paylink.payment.dto.PaymentDtos.CreatePaymentRequest;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentResponse;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.fraud.FraudCheckService;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.service.PaymentCreationResult;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import com.paylink.paylink.payment.service.PaymentProcessingService;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeQuoteResponse;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.service.FeeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that payment completion is never blocked or rolled back when notification delivery throws.
 */
@ExtendWith(MockitoExtension.class)
class PaymentCompletionNonBlockingNotificationTest {

	@Mock
	private AccountService accountService;
	@Mock
	private BillerCatalogService billerCatalogService;
	@Mock
	private FeeService feeService;
	@Mock
	private FraudCheckService fraudCheckService;
	@Mock
	private PaymentLifecycleService paymentLifecycleService;
	@Mock
	private BillerIntegrationGateway billerGateway;
	@Mock
	private PaymentRepository paymentRepository;
	@Mock
	private IdempotencyService idempotencyService;
	@Mock
	private BillerRepository billerRepository;

	@Test
	void paymentCompletesNormallyEvenWhenNotificationPortThrowsRuntimeException() {
		UUID customerId = UUID.randomUUID();
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();
		UUID paymentId = UUID.randomUUID();
		String hash = "a".repeat(64);

		Payment initiated = Payment.create(
				customerId, billerId, serviceId,
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"k-nb-1", hash
		);
		initiated.setPaymentId(paymentId);

		Payment held = Payment.create(
				customerId, billerId, serviceId,
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"k-nb-1", hash
		);
		held.setPaymentId(paymentId);
		held.markFundsHeld(UUID.randomUUID(), UUID.randomUUID());

		Payment sent = Payment.create(
				customerId, billerId, serviceId,
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"k-nb-1", hash
		);
		sent.setPaymentId(paymentId);
		sent.markFundsHeld(held.getWalletId(), held.getHoldTransactionId());
		sent.markSentToBiller(null);

		Payment completed = Payment.create(
				customerId, billerId, serviceId,
				new BigDecimal("100.00"), new BigDecimal("2.50"),
				"k-nb-1", hash
		);
		completed.setPaymentId(paymentId);
		completed.markFundsHeld(held.getWalletId(), held.getHoldTransactionId());
		completed.markSentToBiller("EXT-1");
		completed.markCompleted(UUID.randomUUID(), "EXT-1");

		when(idempotencyService.hashRequest(eq("PROCESS_PAYMENT"), eq(customerId), any())).thenReturn(hash);
		when(paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, "k-nb-1")).thenReturn(Optional.empty());
		when(billerCatalogService.validateServiceForPayment(eq(billerId), eq(serviceId), any(), any()))
				.thenReturn(new PaymentEligibilityResponse(
						billerId, "ELECTROCO", serviceId, "ELECTRICITY_BILL",
						ServiceCategory.ELECTRICITY, new BigDecimal("10.00"), new BigDecimal("10000.00"), true
				));
		when(feeService.calculateFee(eq(ServiceCategory.ELECTRICITY), any(), any()))
				.thenReturn(new FeeQuoteResponse(
						ServiceCategory.ELECTRICITY,
						new BigDecimal("100.00"),
						new BigDecimal("2.50"),
						BigDecimal.ZERO,
						new BigDecimal("2.50"),
						new BigDecimal("102.50"),
						null,
						FeeStrategyType.FIXED
				));
		when(paymentLifecycleService.createPayment(any(), any(), any(), any(), any(), any(), any()))
				.thenReturn(new PaymentCreationResult(initiated, true));
		when(paymentLifecycleService.holdFunds(paymentId, customerId)).thenReturn(held);
		when(paymentLifecycleService.markSentToBiller(paymentId, customerId, null)).thenReturn(sent);
		when(billerGateway.submitPayment(any())).thenReturn(BillerPaymentResult.succeeded("EXT-1", "Paid"));
		when(paymentLifecycleService.markCompleted(paymentId, customerId, "EXT-1")).thenReturn(completed);

		PaymentNotificationPort failingNotificationPort = event -> {
			throw new IllegalStateException("Notification database unavailable");
		};
		PaymentDomainNotificationBridge bridge = new PaymentDomainNotificationBridge(
				failingNotificationPort, paymentRepository, billerRepository, "EGP"
		);
		ApplicationEventPublisher inlinePublisher = event -> {
			if (event instanceof com.paylink.paylink.payment.event.PaymentStatusChangedEvent domainEvent) {
				bridge.onPaymentDomainStatusChanged(domainEvent);
			}
		};

		PaymentProcessingService processingService = new PaymentProcessingService(
				accountService,
				billerCatalogService,
				feeService,
				fraudCheckService,
				paymentLifecycleService,
				billerGateway,
				paymentRepository,
				idempotencyService,
				inlinePublisher
		);

		PaymentResponse response = processingService.processPayment(
				customerId,
				new CreatePaymentRequest(billerId, serviceId, new BigDecimal("100.00"), null, Map.of("meterNumber", "12345678")),
				"k-nb-1"
		);

		assertThat(response.status()).isEqualTo(PaymentStatus.COMPLETED);
		verify(paymentLifecycleService).markCompleted(paymentId, customerId, "EXT-1");
	}
}
