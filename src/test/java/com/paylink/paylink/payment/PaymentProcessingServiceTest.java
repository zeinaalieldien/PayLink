package com.paylink.paylink.payment;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.biller.dto.BillerDtos.PaymentEligibilityResponse;
import com.paylink.paylink.biller.exception.BillerOrServiceDisabledException;
import com.paylink.paylink.biller.service.BillerCatalogService;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.common.idempotency.IdempotencyService;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.payment.dto.PaymentDtos.CreatePaymentRequest;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentResponse;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentStatusHistoryResponse;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.entity.PaymentStatusHistory;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
import com.paylink.paylink.payment.fraud.FraudCheckException;
import com.paylink.paylink.payment.fraud.FraudCheckService;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import com.paylink.paylink.payment.service.PaymentCreationResult;
import com.paylink.paylink.payment.service.PaymentProcessingService;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeQuoteResponse;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.service.FeeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentProcessingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-17T07:30:00Z");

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
    private ApplicationEventPublisher eventPublisher;

    private PaymentProcessingService service;
    private UUID customerId;
    private UUID walletId;
    private UUID billerId;
    private UUID serviceId;

    @BeforeEach
    void setUp() {
        service = new PaymentProcessingService(
                accountService,
                billerCatalogService,
                feeService,
                fraudCheckService,
                paymentLifecycleService,
                billerGateway,
                paymentRepository,
                idempotencyService,
                eventPublisher,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        customerId = UUID.randomUUID();
        walletId = UUID.randomUUID();
        billerId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
    }

    @Test
    void processesSuccessfulPaymentEndToEndAndPublishesEvents() {
        CreatePaymentRequest request = sampleRequest("100.00");
        stubPreChecks("100.00", "2.50", "102.50");

        Payment initiated = createPaymentEntity("100.00", "2.50", "idem-ok");
        Payment held = cloneWithStatus(initiated, PaymentStatus.FUNDS_HELD, true, null);
        Payment sent = cloneWithStatus(held, PaymentStatus.SENT_TO_BILLER, true, null);
        Payment completed = cloneWithStatus(sent, PaymentStatus.COMPLETED, false, "BILLER-OK-1");

        when(paymentLifecycleService.createPayment(eq(customerId), eq(billerId), eq(serviceId), eq(new BigDecimal("100.00")), eq(new BigDecimal("2.50")), eq("idem-ok"), anyString())).thenReturn(new PaymentCreationResult(initiated, true));
        when(paymentLifecycleService.holdFunds(initiated.getPaymentId(), customerId)).thenReturn(held);
        when(paymentLifecycleService.markSentToBiller(initiated.getPaymentId(), customerId, null)).thenReturn(sent);
        when(billerGateway.submitPayment(any()))
                .thenReturn(BillerPaymentResult.succeeded("BILLER-OK-1", "Paid"));
        when(paymentLifecycleService.markCompleted(initiated.getPaymentId(), customerId, "BILLER-OK-1"))
                .thenReturn(completed);

        PaymentResponse response = service.processPayment(customerId, request, "idem-ok");

        assertThat(response.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(response.amount()).isEqualByComparingTo("100.00");
        assertThat(response.feeAmount()).isEqualByComparingTo("2.50");
        assertThat(response.totalAmount()).isEqualByComparingTo("102.50");
        assertThat(response.billerReference()).isEqualTo("BILLER-OK-1");
        assertThat(response.fundsHeld()).isFalse();

        ArgumentCaptor<PaymentStatusChangedEvent> events = ArgumentCaptor.forClass(PaymentStatusChangedEvent.class);
        verify(eventPublisher, times(4)).publishEvent(events.capture());
        assertThat(events.getAllValues())
                .extracting(PaymentStatusChangedEvent::newStatus)
                .containsExactly(
                        PaymentStatus.INITIATED,
                        PaymentStatus.FUNDS_HELD,
                        PaymentStatus.SENT_TO_BILLER,
                        PaymentStatus.COMPLETED
                );
    }

    @Test
    void rejectsOnInsufficientWalletBalanceAndMarksPaymentRejected() {
        CreatePaymentRequest request = sampleRequest("100.00");
        stubPreChecks("100.00", "2.50", "102.50");

        Payment initiated = createPaymentEntity("100.00", "2.50", "idem-insuff");
        Payment rejected = cloneWithStatus(initiated, PaymentStatus.REJECTED, false, null);
        rejected.setFailureReason("Insufficient available balance to hold funds");

        when(paymentLifecycleService.createPayment(any(), any(), any(), any(), any(), eq("idem-insuff"), anyString())).thenReturn(new PaymentCreationResult(initiated, true));
        when(paymentLifecycleService.holdFunds(initiated.getPaymentId(), customerId))
                .thenThrow(new InsufficientFundsException("Insufficient available balance to hold funds"));
        when(paymentLifecycleService.markRejected(eq(initiated.getPaymentId()), eq(customerId), anyString()))
                .thenReturn(rejected);

        assertThatThrownBy(() -> service.processPayment(customerId, request, "idem-insuff"))
                .isInstanceOf(InsufficientFundsException.class);

        verify(paymentLifecycleService).markRejected(eq(initiated.getPaymentId()), eq(customerId), anyString());
        verifyNoInteractions(billerGateway);
    }

    @Test
    void stopsBeforeHoldingFundsOnInactiveBillerInvalidServiceInvalidAmountAndFraudRejection() {
        CreatePaymentRequest request = sampleRequest("100.00");
        when(idempotencyService.hashRequest(anyString(), any(), anyString())).thenReturn("hash-1");
        when(accountService.requireActiveUser(customerId)).thenReturn(new User());

        when(billerCatalogService.validateServiceForPayment(any(), any(), any(), any()))
                .thenThrow(new BillerOrServiceDisabledException("Biller 'ELECTROCO' is currently disabled"));
        assertThatThrownBy(() -> service.processPayment(customerId, request, "k1"))
                .isInstanceOf(BillerOrServiceDisabledException.class);

        org.mockito.Mockito.doThrow(new ResourceNotFoundException("Service not found"))
                .when(billerCatalogService).validateServiceForPayment(any(), any(), any(), any());
        assertThatThrownBy(() -> service.processPayment(customerId, request, "k2"))
                .isInstanceOf(ResourceNotFoundException.class);

        org.mockito.Mockito.doThrow(new InvalidOperationException("Payment amount must be at least 10.00 EGP"))
                .when(billerCatalogService).validateServiceForPayment(any(), any(), any(), any());
        assertThatThrownBy(() -> service.processPayment(customerId, request, "k3"))
                .isInstanceOf(InvalidOperationException.class);

        org.mockito.Mockito.doReturn(eligible())
                .when(billerCatalogService).validateServiceForPayment(any(), any(), any(), any());
        when(feeService.calculateFee(ServiceCategory.ELECTRICITY, new BigDecimal("100.00"), null))
                .thenReturn(feeQuote("100.00", "2.50", "102.50"));
        doThrow(new FraudCheckException("Velocity limit exceeded"))
                .when(fraudCheckService).checkPayment(any());

        assertThatThrownBy(() -> service.processPayment(customerId, request, "k4"))
                .isInstanceOf(FraudCheckException.class);

        verifyNoInteractions(paymentLifecycleService, billerGateway);
    }

    @Test
    void billerConfirmedFailureMarksFailedReleasesWalletHoldAndTransitionsToRefunded() {
        CreatePaymentRequest request = sampleRequest("100.00");
        stubPreChecks("100.00", "2.50", "102.50");

        Payment initiated = createPaymentEntity("100.00", "2.50", "idem-fail");
        Payment held = cloneWithStatus(initiated, PaymentStatus.FUNDS_HELD, true, null);
        Payment sent = cloneWithStatus(held, PaymentStatus.SENT_TO_BILLER, true, null);
        Payment failed = cloneWithStatus(sent, PaymentStatus.FAILED, true, null);
        Payment refunded = cloneWithStatus(failed, PaymentStatus.REFUNDED, false, null);

        when(paymentLifecycleService.createPayment(any(), any(), any(), any(), any(), eq("idem-fail"), anyString())).thenReturn(new PaymentCreationResult(initiated, true));
        when(paymentLifecycleService.holdFunds(initiated.getPaymentId(), customerId)).thenReturn(held);
        when(paymentLifecycleService.markSentToBiller(initiated.getPaymentId(), customerId, null)).thenReturn(sent);
        when(billerGateway.submitPayment(any()))
                .thenReturn(BillerPaymentResult.failed("BILLER-FAIL", "Invalid meter"));
        when(paymentLifecycleService.markFailed(initiated.getPaymentId(), customerId, "Invalid meter"))
                .thenReturn(failed);
        when(paymentLifecycleService.refundFailedPayment(initiated.getPaymentId(), customerId, "Invalid meter"))
                .thenReturn(refunded);

        PaymentResponse response = service.processPayment(customerId, request, "idem-fail");

        assertThat(response.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(response.fundsHeld()).isFalse();
        verify(paymentLifecycleService).markFailed(initiated.getPaymentId(), customerId, "Invalid meter");
        verify(paymentLifecycleService).refundFailedPayment(initiated.getPaymentId(), customerId, "Invalid meter");
    }

    @Test
    void billerTimeoutTransitionsToUnknownAndRetainsWalletHold() {
        CreatePaymentRequest request = sampleRequest("100.00");
        stubPreChecks("100.00", "2.50", "102.50");

        Payment initiated = createPaymentEntity("100.00", "2.50", "idem-to");
        Payment held = cloneWithStatus(initiated, PaymentStatus.FUNDS_HELD, true, null);
        Payment sent = cloneWithStatus(held, PaymentStatus.SENT_TO_BILLER, true, null);
        Payment unknown = cloneWithStatus(sent, PaymentStatus.UNKNOWN, true, null);
        unknown.setTimedOutAt(NOW);
        unknown.setNextRetryAt(NOW.plusSeconds(60));

        when(paymentLifecycleService.createPayment(any(), any(), any(), any(), any(), eq("idem-to"), anyString())).thenReturn(new PaymentCreationResult(initiated, true));
        when(paymentLifecycleService.holdFunds(initiated.getPaymentId(), customerId)).thenReturn(held);
        when(paymentLifecycleService.markSentToBiller(initiated.getPaymentId(), customerId, null)).thenReturn(sent);
        when(billerGateway.submitPayment(any())).thenThrow(new RuntimeException("Read timed out after 10s"));
        when(paymentLifecycleService.markUnknown(
                eq(initiated.getPaymentId()),
                eq(customerId),
                anyString(),
                eq(NOW.plusSeconds(60))))
                .thenReturn(unknown);

        PaymentResponse response = service.processPayment(customerId, request, "idem-to");

        assertThat(response.status()).isEqualTo(PaymentStatus.UNKNOWN);
        assertThat(response.fundsHeld()).isTrue();
        assertThat(response.statusMessage()).contains("still being processed");
        assertThat(response.timedOutAt()).isEqualTo(NOW);
        assertThat(response.nextRetryAt()).isEqualTo(NOW.plusSeconds(60));
        verify(billerGateway, times(1)).submitPayment(any());
        verify(paymentLifecycleService, never()).markFailed(any(), any(), anyString());
        verify(paymentLifecycleService, never()).refundFailedPayment(any(), any(), anyString());
        verify(paymentLifecycleService, never()).markCompleted(any(), any(), anyString());
    }

    @Test
    void retrievesPaymentByIdReferenceHistoryAndEnforcesCustomerOwnership() {
        Payment payment = createPaymentEntity("100.00", "2.50", "idem-get");
        payment.markFundsHeld(walletId, UUID.randomUUID());

        AuthenticatedActor owner = new AuthenticatedActor(customerId, "c@paylink.eg", "CUSTOMER");
        AuthenticatedActor otherCustomer = new AuthenticatedActor(UUID.randomUUID(), "o@paylink.eg", "CUSTOMER");
        AuthenticatedActor support = new AuthenticatedActor(UUID.randomUUID(), "s@paylink.eg", "SUPPORT");

        when(paymentLifecycleService.getPayment(payment.getPaymentId())).thenReturn(payment);
        when(paymentRepository.findByPaymentReference(payment.getPaymentReference())).thenReturn(Optional.of(payment));

        PaymentStatusHistory historyRow = new PaymentStatusHistory();
        historyRow.setHistoryId(UUID.randomUUID());
        historyRow.setPaymentId(payment.getPaymentId());
        historyRow.setOldStatus(null);
        historyRow.setNewStatus(PaymentStatus.INITIATED);
        historyRow.setChangedAt(NOW);
        when(paymentLifecycleService.getStatusHistory(payment.getPaymentId())).thenReturn(List.of(historyRow));

        assertThat(service.getPaymentById(payment.getPaymentId(), owner).paymentReference())
                .isEqualTo(payment.getPaymentReference());
        assertThat(service.getPaymentByReference(payment.getPaymentReference(), support).paymentId())
                .isEqualTo(payment.getPaymentId());
        List<PaymentStatusHistoryResponse> history = service.getPaymentHistory(payment.getPaymentId(), owner);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).newStatus()).isEqualTo(PaymentStatus.INITIATED);

        assertThatThrownBy(() -> service.getPaymentById(payment.getPaymentId(), otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getPaymentByReference(payment.getPaymentReference(), otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getPaymentHistory(payment.getPaymentId(), otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getPaymentByReference("  ", owner))
                .isInstanceOf(InvalidOperationException.class);

        when(paymentRepository.findByCustomerIdOrderByCreatedAtDesc(customerId)).thenReturn(List.of(payment));
        assertThat(service.getCustomerPayments(customerId)).hasSize(1);
    }

    @Test
    void idempotentReplayReturnsOriginalPaymentWithoutRepeatingChargesAndRejectsConflicts() {
        CreatePaymentRequest request = sampleRequest("100.00");

        Payment existing = createPaymentEntity("100.00", "2.50", "idem-replay");
        existing.markFundsHeld(walletId, UUID.randomUUID());
        existing.markSentToBiller("BILLER-1");
        existing.markCompleted(UUID.randomUUID(), "BILLER-1");

        String sha = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        when(idempotencyService.hashRequest(eq("PROCESS_PAYMENT"), eq(customerId), anyString()))
                .thenReturn(sha);
        when(paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, "idem-replay"))
                .thenReturn(Optional.of(existing));

        PaymentResponse replay = service.processPayment(customerId, request, "idem-replay");
        assertThat(replay.paymentId()).isEqualTo(existing.getPaymentId());
        assertThat(replay.status()).isEqualTo(PaymentStatus.COMPLETED);
        verifyNoInteractions(accountService, billerCatalogService, feeService, fraudCheckService, paymentLifecycleService, billerGateway);

        when(idempotencyService.hashRequest(eq("PROCESS_PAYMENT"), eq(customerId), anyString()))
                .thenReturn("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        assertThatThrownBy(() -> service.processPayment(customerId, request, "idem-replay"))
                .isInstanceOf(com.paylink.paylink.common.exception.IdempotencyConflictException.class);
    }

    @Test
    void handlesConcurrentCreateRaceAndValidatesMandatoryArguments() {
        CreatePaymentRequest request = sampleRequest("100.00");
        assertThatThrownBy(() -> service.processPayment(null, request, "k"))
                .isInstanceOf(InvalidOperationException.class);
        assertThatThrownBy(() -> service.processPayment(customerId, null, "k"))
                .isInstanceOf(InvalidOperationException.class);
        assertThatThrownBy(() -> service.processPayment(customerId, request, "x".repeat(101)))
                .isInstanceOf(InvalidOperationException.class);

        String sha = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        when(idempotencyService.hashRequest(eq("PROCESS_PAYMENT"), eq(customerId), anyString())).thenReturn(sha);
        when(paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, "idem-race"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(createPaymentEntity("100.00", "2.50", "idem-race")));
        when(accountService.requireActiveUser(customerId)).thenReturn(new User());
        when(billerCatalogService.validateServiceForPayment(any(), any(), any(), any())).thenReturn(eligible());
        when(feeService.calculateFee(ServiceCategory.ELECTRICITY, new BigDecimal("100.00"), null))
                .thenReturn(feeQuote("100.00", "2.50", "102.50"));
        when(paymentLifecycleService.createPayment(any(), any(), any(), any(), any(), eq("idem-race"), eq(sha)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("uk_payments_customer_idempotency"));

        PaymentResponse winner = service.processPayment(customerId, request, "idem-race");
        assertThat(winner.status()).isEqualTo(PaymentStatus.INITIATED);
        verifyNoInteractions(billerGateway);
    }

    private void stubPreChecks(String base, String fee, String total) {
        when(idempotencyService.hashRequest(anyString(), any(), anyString())).thenReturn("hash-1");
        when(paymentRepository.findByCustomerIdAndIdempotencyKey(eq(customerId), anyString()))
                .thenReturn(Optional.empty());
        when(accountService.requireActiveUser(customerId)).thenReturn(new User());
        when(billerCatalogService.validateServiceForPayment(any(), any(), any(), any()))
                .thenReturn(eligible());
        when(feeService.calculateFee(ServiceCategory.ELECTRICITY, new BigDecimal(base), null))
                .thenReturn(feeQuote(base, fee, total));
    }

    private CreatePaymentRequest sampleRequest(String amount) {
        return new CreatePaymentRequest(
                billerId,
                serviceId,
                new BigDecimal(amount),
                null,
                Map.of("meterNumber", "12345678")
        );
    }

    private PaymentEligibilityResponse eligible() {
        return new PaymentEligibilityResponse(
                billerId, "ELECTROCO", serviceId, "ELECTRICITY_BILL",
                ServiceCategory.ELECTRICITY, new BigDecimal("10.00"), new BigDecimal("10000.00"), true
        );
    }

    private FeeQuoteResponse feeQuote(String base, String fee, String total) {
        return new FeeQuoteResponse(
                ServiceCategory.ELECTRICITY,
                new BigDecimal(base),
                new BigDecimal(fee),
                BigDecimal.ZERO,
                new BigDecimal(fee),
                new BigDecimal(total),
                null,
                FeeStrategyType.FIXED
        );
    }

    private Payment createPaymentEntity(String amount, String fee, String key) {
        Payment p = Payment.create(customerId, billerId, serviceId, new BigDecimal(amount), new BigDecimal(fee), key, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        p.setPaymentId(UUID.randomUUID());
        return p;
    }

    private Payment cloneWithStatus(Payment src, PaymentStatus status, boolean held, String billerRef) {
        Payment p = Payment.create(
                src.getCustomerId(), src.getBillerId(), src.getServiceId(),
                src.getAmount(), src.getFeeAmount(), src.getIdempotencyKey(), src.getRequestHash()
        );
        p.setPaymentId(src.getPaymentId());
        p.setPaymentReference(src.getPaymentReference());
        p.setWalletId(walletId);
        p.setStatus(status);
        p.setFundsHeld(held);
        p.setBillerReference(billerRef);
        return p;
    }
}