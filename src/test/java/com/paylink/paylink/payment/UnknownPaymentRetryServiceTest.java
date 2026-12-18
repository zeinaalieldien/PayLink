
package com.paylink.paylink.payment;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.gateway.RetryCapability;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink.payment.retry.PaymentRetryCommand;
import com.paylink.paylink.payment.retry.PaymentRetryPolicy;
import com.paylink.paylink.payment.retry.RetryExecutionOutcome;
import com.paylink.paylink.payment.retry.UnknownPaymentRetryService;
import com.paylink.paylink.payment.retry.UnknownPaymentRetryStore;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import com.paylink.paylink.payment.service.TopUpNetPaymentCallbackHandler;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletTransactionStatus;
import com.paylink.paylink.wallet.entity.WalletTransactionType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UnknownPaymentRetryServiceTest {

        private static final Instant T0 = Instant.parse("2026-12-17T12:00:00Z");

        @Mock
        private PaymentRepository paymentRepository;
        @Mock
        private PaymentStatusHistoryRepository historyRepository;
        @Mock
        private BillerRepository billerRepository;
        @Mock
        private WalletService walletService;
        @Mock
        private AuditService auditService;
        @Mock
        private BillerIntegrationGateway billerGateway;
        @Mock
        private ApplicationEventPublisher eventPublisher;

        private AtomicReference<Instant> currentInstant;
        private PaymentLifecycleService lifecycleService;
        private UnknownPaymentRetryStore retryStore;
        private UnknownPaymentRetryService retryService;
        private TopUpNetPaymentCallbackHandler callbackHandler;
        private UUID customerId;
        private UUID walletId;
        private UUID billerId;
        private UUID serviceId;

        @BeforeEach
        void setUp() {
                currentInstant = new AtomicReference<>(T0);
                Clock mutableClock = new Clock() {
                        @Override
                        public ZoneOffset getZone() {
                                return ZoneOffset.UTC;
                        }

                        @Override
                        public Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public Instant instant() {
                                return currentInstant.get();
                        }
                };

                lifecycleService = new PaymentLifecycleService(
                                paymentRepository, historyRepository, walletService, auditService, mutableClock
                );

                retryStore = new UnknownPaymentRetryStore(paymentRepository, billerRepository);

                retryService = new UnknownPaymentRetryService(
                                paymentRepository,
                                retryStore,
                                lifecycleService,
                                billerGateway,
                                PaymentRetryPolicy.defaultPolicy(),
                                auditService,
                                eventPublisher,
                                mutableClock
                );

                callbackHandler = new TopUpNetPaymentCallbackHandler(retryService);

                customerId = UUID.randomUUID();
                walletId = UUID.randomUUID();
                billerId = UUID.randomUUID();
                serviceId = UUID.randomUUID();

                lenient().when(paymentRepository.saveAndFlush(any(Payment.class)))
                                .thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        void laterSuccessfulConfirmationTransitionsToCompletedAndCapturesHeldFundsWithoutResubmitting() {
                Payment payment = unknownPayment("ELECTROCO", T0);
                stubPaymentLookup(payment);
                stubBillerCode("ELECTROCO");

                when(billerGateway.getRetryCapability("ELECTROCO"))
                                .thenReturn(RetryCapability.STATUS_INQUIRY);

                when(billerGateway.queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null))
                                .thenReturn(BillerPaymentResult.succeeded("ELC-CONFIRMED-1", "Paid"));

                UUID settleTxId = UUID.randomUUID();

                when(walletService.settleHoldWithFee(
                                eq(customerId),
                                eq(walletId),
                                eq(new BigDecimal("100.00")),
                                eq(new BigDecimal("2.50")),
                                eq(payment.getPaymentReference()),
                                eq("pay-settle:" + payment.getPaymentId())))
                                .thenReturn(walletOp(
                                                settleTxId,
                                                WalletTransactionType.SETTLE_CAPTURE,
                                                "102.50"));

                currentInstant.set(T0.plus(1, ChronoUnit.MINUTES));

                PaymentRetryCommand command = retryService.createRetryCommand(payment.getPaymentId());
                RetryExecutionOutcome outcome = command.execute();

                assertThat(outcome).isEqualTo(RetryExecutionOutcome.RESOLVED_COMPLETED);
                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
                assertThat(payment.isFundsHeld()).isFalse();
                assertThat(payment.getBillerReference()).isEqualTo("ELC-CONFIRMED-1");
                assertThat(payment.getNextRetryAt()).isNull();
                assertThat(payment.getRetryLeaseUntil()).isNull();

                verify(billerGateway, never()).submitPayment(any());
                verify(billerGateway, times(1)).queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null);
                verify(walletService, times(1)).settleHoldWithFee(
                                any(), any(), any(), any(), any(), any());
                verify(walletService, never()).releaseHold(any(), any(), any());
                verify(auditService).record(
                                eq(customerId),
                                eq("PAYMENT_RETRY_ATTEMPT"),
                                eq("PAYMENT"),
                                eq(payment.getPaymentId().toString()),
                                contains("SUCCEEDED"));
                verify(eventPublisher).publishEvent(any(PaymentStatusChangedEvent.class));
        }

        @Test
        void laterFailedConfirmationTransitionsToFailedAndReleasesHeldFunds() {
                Payment payment = unknownPayment("ELECTROCO", T0);
                stubPaymentLookup(payment);
                stubBillerCode("ELECTROCO");

                when(billerGateway.getRetryCapability("ELECTROCO"))
                                .thenReturn(RetryCapability.STATUS_INQUIRY);

                when(billerGateway.queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null))
                                .thenReturn(BillerPaymentResult.failed("ELC-FAIL-1", "Meter disconnected"));

                UUID releaseTxId = UUID.randomUUID();

                when(walletService.releaseHold(
                                eq(customerId),
                                any(),
                                eq("pay-release:" + payment.getPaymentId())))
                                .thenReturn(walletOp(
                                                releaseTxId,
                                                WalletTransactionType.RELEASE_HOLD,
                                                "102.50"));

                currentInstant.set(T0.plus(1, ChronoUnit.MINUTES));

                RetryExecutionOutcome outcome = retryService.retryPayment(payment.getPaymentId());

                assertThat(outcome).isEqualTo(RetryExecutionOutcome.RESOLVED_FAILED);
                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
                assertThat(payment.isFundsHeld()).isFalse();
                assertThat(payment.getReleaseTransactionId()).isEqualTo(releaseTxId);
                assertThat(payment.getNextRetryAt()).isNull();

                verify(billerGateway, never()).submitPayment(any());
                verify(walletService, times(1)).releaseHold(any(), any(), any());
                verify(walletService, never()).settleHoldWithFee(
                                any(), any(), any(), any(), any(), any());
        }

        @Test
        void repeatedRetriesFollow1m5m15mScheduleAndEscalateAtMaxLimitWhileRetainingHold() {
                Payment payment = unknownPayment("ELECTROCO", T0);
                stubPaymentLookup(payment);
                stubBillerCode("ELECTROCO");

                when(billerGateway.getRetryCapability("ELECTROCO"))
                                .thenReturn(RetryCapability.STATUS_INQUIRY);

                when(billerGateway.queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null))
                                .thenReturn(BillerPaymentResult.timeoutOrUnknown(null, "Still processing"));

                when(paymentRepository
                                .findByStatusAndReconciliationRequiredFalseAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
                                                eq(PaymentStatus.UNKNOWN), any()))
                                .thenAnswer(inv -> {
                                        Instant now = inv.getArgument(1);

                                        if (payment.getStatus() == PaymentStatus.UNKNOWN
                                                        && !payment.isReconciliationRequired()
                                                        && payment.getNextRetryAt() != null
                                                        && !payment.getNextRetryAt().isAfter(now)) {
                                                return List.of(payment);
                                        }

                                        return List.of();
                                });

                assertThat(payment.getTimedOutAt()).isEqualTo(T0);
                assertThat(payment.getNextRetryAt()).isEqualTo(T0.plus(1, ChronoUnit.MINUTES));

                // Not due yet at T0 + 30 seconds.
                currentInstant.set(T0.plusSeconds(30));
                assertThat(retryService.processDueRetries()).isZero();

                // Retry 1: next retry after 5 minutes.
                Instant t1 = T0.plus(1, ChronoUnit.MINUTES);
                currentInstant.set(t1);

                assertThat(retryService.processDueRetries()).isEqualTo(1);
                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
                assertThat(payment.isFundsHeld()).isTrue();
                assertThat(payment.getRetryCount()).isEqualTo(1);
                assertThat(payment.getLastRetryAt()).isEqualTo(t1);
                assertThat(payment.getNextRetryAt()).isEqualTo(t1.plus(5, ChronoUnit.MINUTES));

                // Retry 2: next retry after 15 minutes.
                Instant t2 = t1.plus(5, ChronoUnit.MINUTES);
                currentInstant.set(t2);

                assertThat(retryService.processDueRetries()).isEqualTo(1);
                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
                assertThat(payment.isFundsHeld()).isTrue();
                assertThat(payment.getRetryCount()).isEqualTo(2);
                assertThat(payment.getLastRetryAt()).isEqualTo(t2);
                assertThat(payment.getNextRetryAt()).isEqualTo(t2.plus(15, ChronoUnit.MINUTES));

                // Retry 3: maximum reached; escalate and retain the hold.
                Instant t3 = t2.plus(15, ChronoUnit.MINUTES);
                currentInstant.set(t3);

                assertThat(retryService.processDueRetries()).isEqualTo(1);
                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
                assertThat(payment.isFundsHeld()).isTrue();
                assertThat(payment.getRetryCount()).isEqualTo(3);
                assertThat(payment.isReconciliationRequired()).isTrue();
                assertThat(payment.getEscalatedAt()).isEqualTo(t3);
                assertThat(payment.getNextRetryAt()).isNull();

                // Further scheduler ticks must not retry again.
                currentInstant.set(t3.plus(1, ChronoUnit.HOURS));

                assertThat(retryService.processDueRetries()).isZero();
                assertThat(retryService.retryPayment(payment.getPaymentId()))
                                .isEqualTo(RetryExecutionOutcome.SKIPPED_ESCALATED);

                verify(billerGateway, times(3)).queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null);
                verify(billerGateway, never()).submitPayment(any());
                verify(walletService, never()).releaseHold(any(), any(), any());
                verify(walletService, never()).settleHoldWithFee(
                                any(), any(), any(), any(), any(), any());
                verify(auditService).record(
                                eq(customerId),
                                eq("PAYMENT_RETRY_ESCALATED"),
                                eq("PAYMENT"),
                                eq(payment.getPaymentId().toString()),
                                anyString());
        }

        @Test
        void concurrentRetryExecutionsCannotProcessSamePaymentSimultaneously() throws Exception {
                Payment payment = unknownPayment("ELECTROCO", T0);
                stubPaymentLookup(payment);
                stubBillerCode("ELECTROCO");

                CountDownLatch queryStarted = new CountDownLatch(1);
                CountDownLatch allowQueryFinish = new CountDownLatch(1);

                when(billerGateway.getRetryCapability("ELECTROCO"))
                                .thenReturn(RetryCapability.STATUS_INQUIRY);

                when(billerGateway.queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null))
                                .thenAnswer(inv -> {
                                        queryStarted.countDown();
                                        allowQueryFinish.await(5, TimeUnit.SECONDS);
                                        return BillerPaymentResult.succeeded("ELC-CONC-1", "Paid");
                                });

                UUID settleTxId = UUID.randomUUID();

                when(walletService.settleHoldWithFee(any(), any(), any(), any(), any(), any()))
                                .thenReturn(walletOp(
                                                settleTxId,
                                                WalletTransactionType.SETTLE_CAPTURE,
                                                "102.50"));

                currentInstant.set(T0.plus(1, ChronoUnit.MINUTES));

                ExecutorService pool = Executors.newFixedThreadPool(2);

                try {
                        Future<RetryExecutionOutcome> first = pool.submit(
                                        () -> retryService.retryPayment(payment.getPaymentId()));

                        assertThat(queryStarted.await(3, TimeUnit.SECONDS)).isTrue();

                        Future<RetryExecutionOutcome> second = pool.submit(
                                        () -> retryService.retryPayment(payment.getPaymentId()));

                        assertThat(second.get(3, TimeUnit.SECONDS))
                                        .isEqualTo(RetryExecutionOutcome.SKIPPED_CONCURRENT);

                        allowQueryFinish.countDown();

                        assertThat(first.get(3, TimeUnit.SECONDS))
                                        .isEqualTo(RetryExecutionOutcome.RESOLVED_COMPLETED);

                } finally {
                        pool.shutdownNow();
                }

                verify(billerGateway, times(1)).queryPaymentStatus(
                                "ELECTROCO", payment.getPaymentReference(), null);
                verify(billerGateway, never()).submitPayment(any());
                verify(walletService, times(1)).settleHoldWithFee(
                                any(), any(), any(), any(), any(), any());
        }

        @Test
        void activeDatabaseLeaseBlocksSecondWorkerAcrossInstances() {
                Payment payment = unknownPayment("ELECTROCO", T0);
                payment.setRetryLeaseUntil(T0.plusSeconds(90));

                when(paymentRepository.findByIdForUpdate(payment.getPaymentId()))
                                .thenReturn(Optional.of(payment));

                currentInstant.set(T0.plus(1, ChronoUnit.MINUTES));

                RetryExecutionOutcome outcome = retryService.retryPayment(payment.getPaymentId());

                assertThat(outcome).isEqualTo(RetryExecutionOutcome.SKIPPED_CONCURRENT);

                verify(billerGateway, never()).queryPaymentStatus(anyString(), anyString(), any());
                verify(billerGateway, never()).submitPayment(any());
        }

        @Test
        void unsupportedBillerKeepsUnknownEscalatesAndNeverResubmitsPayment() {
                Payment payment = unknownPayment("AQUACO", T0);
                stubPaymentLookup(payment);
                stubBillerCode("AQUACO");

                when(billerGateway.getRetryCapability("AQUACO"))
                                .thenReturn(RetryCapability.UNSUPPORTED);

                currentInstant.set(T0.plus(1, ChronoUnit.MINUTES));

                RetryExecutionOutcome outcome = retryService.retryPayment(payment.getPaymentId());

                assertThat(outcome).isEqualTo(RetryExecutionOutcome.ESCALATED_UNSUPPORTED);
                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
                assertThat(payment.isFundsHeld()).isTrue();
                assertThat(payment.isReconciliationRequired()).isTrue();
                assertThat(payment.getNextRetryAt()).isNull();

                verify(billerGateway, never()).submitPayment(any());
                verify(billerGateway, never()).queryPaymentStatus(anyString(), anyString(), any());
                verify(walletService, never()).releaseHold(any(), any(), any());
                verify(walletService, never()).settleHoldWithFee(
                                any(), any(), any(), any(), any(), any());
        }

        @Test
        void topUpNetAsyncCallbacksResolveUnknownPaymentIdempotently() {
                Payment payment = unknownPayment("TOPUPNET", T0);

                when(paymentRepository.findByPaymentReference(payment.getPaymentReference()))
                                .thenReturn(Optional.of(payment));

                when(paymentRepository.findById(payment.getPaymentId()))
                                .thenReturn(Optional.of(payment));

                // Required by resolveAsyncCallback() and its pessimistic-locking lookup.
                when(paymentRepository.findByIdForUpdate(payment.getPaymentId()))
                                .thenReturn(Optional.of(payment));

                UUID settleTxId = UUID.randomUUID();

                when(walletService.settleHoldWithFee(
                                eq(customerId),
                                eq(walletId),
                                eq(new BigDecimal("100.00")),
                                eq(new BigDecimal("2.50")),
                                eq(payment.getPaymentReference()),
                                eq("pay-settle:" + payment.getPaymentId())))
                                .thenReturn(walletOp(
                                                settleTxId,
                                                WalletTransactionType.SETTLE_CAPTURE,
                                                "102.50"));

                callbackHandler.onFinalResult(
                                payment.getPaymentReference(), "TUN-CB-1", "SUCCESS");

                callbackHandler.onFinalResult(
                                payment.getPaymentReference(), "TUN-CB-1", "SUCCESS");

                assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
                assertThat(payment.isFundsHeld()).isFalse();

                verify(walletService, times(1)).settleHoldWithFee(
                                any(), any(), any(), any(), any(), any());
        }

        private Payment unknownPayment(String billerCode, Instant timedOutAt) {
                Payment payment = Payment.create(
                                customerId,
                                billerId,
                                serviceId,
                                new BigDecimal("100.00"),
                                new BigDecimal("2.50"),
                                "idem-" + UUID.randomUUID(),
                                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                );

                payment.setPaymentId(UUID.randomUUID());
                payment.markFundsHeld(walletId, UUID.randomUUID());
                payment.markSentToBiller(null);

                payment.markUnknown(
                                "Biller timeout (" + billerCode + ")",
                                timedOutAt.plus(1, ChronoUnit.MINUTES),
                                timedOutAt
                );

                return payment;
        }

        private void stubPaymentLookup(Payment payment) {
                lenient().when(paymentRepository.findById(payment.getPaymentId()))
                                .thenReturn(Optional.of(payment));

                lenient().when(paymentRepository.findByIdForUpdate(payment.getPaymentId()))
                                .thenReturn(Optional.of(payment));
        }

        private void stubBillerCode(String code) {
                Biller biller = new Biller();
                biller.setBillerId(billerId);
                biller.setCode(code);

                lenient().when(billerRepository.findById(billerId))
                                .thenReturn(Optional.of(biller));
        }

        private WalletOperationResponse walletOp(
                        UUID txId,
                        WalletTransactionType type,
                        String amount
        ) {
                return new WalletOperationResponse(
                                txId,
                                type,
                                walletId,
                                walletId,
                                new BigDecimal(amount),
                                "PAY-REF",
                                WalletTransactionStatus.COMPLETED,
                                new BigDecimal("500.00"),
                                new BigDecimal(amount),
                                Instant.now()
                );
        }
}
