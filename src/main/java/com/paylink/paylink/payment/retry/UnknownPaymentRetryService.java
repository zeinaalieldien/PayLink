
package com.paylink.paylink.payment.retry;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.gateway.RetryCapability;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.retry.UnknownPaymentRetryStore.ClaimResult;
import com.paylink.paylink.payment.service.PaymentLifecycleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates bounded status inquiry retries for {@code UNKNOWN} payments using the Command pattern
 * ({@link VerifyUnknownPaymentCommand}) while ensuring duplicate/concurrent executions never
 * process the same payment simultaneously or issue a second financial charge.
 */
@Service
public class UnknownPaymentRetryService {

    private static final Logger log = LoggerFactory.getLogger(UnknownPaymentRetryService.class);

    private final PaymentRepository paymentRepository;
    private final UnknownPaymentRetryStore retryStore;
    private final PaymentLifecycleService paymentLifecycleService;
    private final BillerIntegrationGateway billerGateway;
    private final PaymentRetryPolicy retryPolicy;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final Set<UUID> inFlightPayments = ConcurrentHashMap.newKeySet();

    @Autowired
    public UnknownPaymentRetryService(
            PaymentRepository paymentRepository,
            UnknownPaymentRetryStore retryStore,
            PaymentLifecycleService paymentLifecycleService,
            BillerIntegrationGateway billerGateway,
            PaymentRetryPolicy retryPolicy,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher
    ) {
        this(
                paymentRepository,
                retryStore,
                paymentLifecycleService,
                billerGateway,
                retryPolicy,
                auditService,
                eventPublisher,
                Clock.systemUTC()
        );
    }

    public UnknownPaymentRetryService(
            PaymentRepository paymentRepository,
            UnknownPaymentRetryStore retryStore,
            PaymentLifecycleService paymentLifecycleService,
            BillerIntegrationGateway billerGateway,
            PaymentRetryPolicy retryPolicy,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher,
            Clock clock
    ) {
        this.paymentRepository = paymentRepository;
        this.retryStore = retryStore;
        this.paymentLifecycleService = paymentLifecycleService;
        this.billerGateway = billerGateway;
        this.retryPolicy = retryPolicy;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    /**
     * Queries all due {@code UNKNOWN} payments and executes a {@link PaymentRetryCommand} for each.
     */
    public int processDueRetries() {
        Instant now = clock.instant();
        List<Payment> duePayments = paymentRepository
                .findByStatusAndReconciliationRequiredFalseAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
                        PaymentStatus.UNKNOWN, now
                );

        int processed = 0;

        for (Payment payment : duePayments) {
            PaymentRetryCommand command = createRetryCommand(payment.getPaymentId());
            RetryExecutionOutcome outcome = command.execute();

            if (outcome != RetryExecutionOutcome.SKIPPED_CONCURRENT
                    && outcome != RetryExecutionOutcome.SKIPPED_NOT_UNKNOWN
                    && outcome != RetryExecutionOutcome.SKIPPED_ESCALATED) {
                processed++;
            }
        }

        return processed;
    }

    public PaymentRetryCommand createRetryCommand(UUID paymentId) {
        return new VerifyUnknownPaymentCommand(paymentId, this);
    }

    public RetryExecutionOutcome retryPayment(UUID paymentId) {
        return createRetryCommand(paymentId).execute();
    }

    RetryExecutionOutcome executeRetry(UUID paymentId) {
        if (!inFlightPayments.add(paymentId)) {
            log.info("Skipping duplicate concurrent retry execution for paymentId={}", paymentId);
            return RetryExecutionOutcome.SKIPPED_CONCURRENT;
        }

        boolean claimed = false;

        try {
            Instant now = clock.instant();

            ClaimResult claim = retryStore.claimForRetry(
                    paymentId,
                    now,
                    retryPolicy.getMaxAttempts(),
                    retryPolicy.getLeaseSeconds()
            );

            if (claim.exhausted()) {
                Payment exhaustedPayment = claim.payment();

                paymentLifecycleService.escalateUnknownToReconciliation(
                        exhaustedPayment.getPaymentId(),
                        exhaustedPayment.getCustomerId(),
                        "Maximum retry limit (" + retryPolicy.getMaxAttempts()
                                + ") reached; escalated for reconciliation"
                );

                log.warn(
                        "Payment paymentId={} ref={} reached max retries ({}); keeping UNKNOWN and escalating",
                        exhaustedPayment.getPaymentId(),
                        exhaustedPayment.getPaymentReference(),
                        retryPolicy.getMaxAttempts()
                );

                return RetryExecutionOutcome.ESCALATED_MAX_RETRIES;
            }

            if (!claim.claimed()) {
                log.debug("Skipped retry for paymentId={}: {}", paymentId, claim.skipOutcome());
                return claim.skipOutcome();
            }

            claimed = true;

            Payment payment = claim.payment();
            String billerCode = claim.billerCode();
            int attemptNumber = payment.getRetryCount() + 1;

            RetryCapability capability = billerGateway.getRetryCapability(billerCode);

            if (capability != RetryCapability.STATUS_INQUIRY) {
                String reason = "Biller " + billerCode
                        + " does not support safe status inquiry (capability=" + capability
                        + "); keeping UNKNOWN and escalating without resubmitting payment";

                log.warn(
                        "Retry attempt #{} aborted for paymentId={} ref={}: {}",
                        attemptNumber,
                        payment.getPaymentId(),
                        payment.getPaymentReference(),
                        reason
                );

                auditService.record(
                        payment.getCustomerId(),
                        "PAYMENT_RETRY_ATTEMPT",
                        "PAYMENT",
                        payment.getPaymentId().toString(),
                        "Attempt #" + attemptNumber
                                + " skipped payment resubmission; capability=" + capability
                );

                paymentLifecycleService.escalateUnknownToReconciliation(
                        payment.getPaymentId(),
                        payment.getCustomerId(),
                        reason
                );

                claimed = false;
                return RetryExecutionOutcome.ESCALATED_UNSUPPORTED;
            }

            log.info(
                    "Executing retry attempt #{} status inquiry for paymentId={} ref={} biller={}",
                    attemptNumber,
                    payment.getPaymentId(),
                    payment.getPaymentReference(),
                    billerCode
            );

            BillerPaymentResult queryResult = queryStatusSafely(payment, billerCode);

            auditService.record(
                    payment.getCustomerId(),
                    "PAYMENT_RETRY_ATTEMPT",
                    "PAYMENT",
                    payment.getPaymentId().toString(),
                    "Attempt #" + attemptNumber
                            + " biller=" + billerCode
                            + " outcome=" + queryResult.outcome()
                            + " message=" + queryResult.message()
            );

            RetryExecutionOutcome outcome = applyQueryResult(
                    payment,
                    attemptNumber,
                    queryResult,
                    now
            );

            claimed = false;
            return outcome;

        } finally {
            if (claimed) {
                try {
                    retryStore.releaseLease(paymentId);
                } catch (RuntimeException ex) {
                    log.error("Failed to release retry lease for paymentId={}", paymentId, ex);
                }
            }

            inFlightPayments.remove(paymentId);
        }
    }

    /**
     * Applies an asynchronous callback outcome using the transactional lifecycle method.
     */
    public void applyAsyncCallbackOutcome(
            String paymentReference,
            String billerTransactionId,
            String callbackStatus
    ) {
        Payment payment = paymentRepository.findByPaymentReference(paymentReference)
                .orElse(null);

        if (payment == null) {
            log.warn("Ignoring async callback for unknown paymentReference={}", paymentReference);
            return;
        }

        UUID paymentId = payment.getPaymentId();

        if (!inFlightPayments.add(paymentId)) {
            log.info(
                    "Callback for paymentId={} ref={} deferred because retry is in flight",
                    paymentId,
                    paymentReference
            );

            throw new IllegalStateException(
                    "Payment retry currently in progress for " + paymentReference
            );
        }

        try {
            Payment current = paymentLifecycleService.getPayment(paymentId);
            PaymentStatus oldStatus = current.getStatus();

            Payment resolved = paymentLifecycleService.resolveAsyncCallback(
                    paymentId,
                    current.getCustomerId(),
                    billerTransactionId,
                    callbackStatus
            );

            if (resolved.getStatus() != oldStatus) {
                String reason;

                if ("SUCCESS".equalsIgnoreCase(callbackStatus)) {
                    reason = "Biller async callback confirmed payment completed";
                } else {
                    reason = "Biller async callback confirmed payment failure; held funds released";
                }

                publishStatusEvent(resolved, oldStatus, reason);

                log.info(
                        "Async callback resolved paymentId={} ref={} -> {}",
                        paymentId,
                        paymentReference,
                        resolved.getStatus()
                );
            } else {
                log.info(
                        "Async callback made no status change for paymentId={} status={}",
                        paymentId,
                        resolved.getStatus()
                );
            }

        } finally {
            inFlightPayments.remove(paymentId);
        }
    }

    private RetryExecutionOutcome applyQueryResult(
            Payment payment,
            int attemptNumber,
            BillerPaymentResult queryResult,
            Instant attemptTime
    ) {
        UUID paymentId = payment.getPaymentId();
        UUID customerId = payment.getCustomerId();

        return switch (queryResult.outcome()) {
            case SUCCEEDED -> {
                String billerRef =
                        (queryResult.billerReference() != null
                                && !queryResult.billerReference().isBlank())
                                ? queryResult.billerReference()
                                : payment.getBillerReference();

                Payment completed = paymentLifecycleService.markCompleted(
                        paymentId,
                        customerId,
                        billerRef
                );

                publishStatusEvent(
                        completed,
                        PaymentStatus.UNKNOWN,
                        "Biller confirmed payment completed on retry #" + attemptNumber
                );

                log.info(
                        "Retry #{} resolved paymentId={} ref={} -> COMPLETED (held funds captured)",
                        attemptNumber,
                        paymentId,
                        payment.getPaymentReference()
                );

                yield RetryExecutionOutcome.RESOLVED_COMPLETED;
            }

            case FAILED -> {
                String reason =
                        (queryResult.message() != null && !queryResult.message().isBlank())
                                ? queryResult.message()
                                : "Biller confirmed payment failure on status inquiry";

                Payment failed = paymentLifecycleService.markFailed(
                        paymentId,
                        customerId,
                        reason
                );

                publishStatusEvent(failed, PaymentStatus.UNKNOWN, reason);

                Payment refunded = paymentLifecycleService.refundFailedPayment(
                        paymentId,
                        customerId,
                        reason
                );

                publishStatusEvent(
                        refunded,
                        PaymentStatus.FAILED,
                        "Held funds released after biller confirmed failure on retry #" + attemptNumber
                );

                log.info(
                        "Retry #{} resolved paymentId={} ref={} -> FAILED and released held funds -> REFUNDED",
                        attemptNumber,
                        paymentId,
                        payment.getPaymentReference()
                );

                yield RetryExecutionOutcome.RESOLVED_FAILED;
            }

            case TIMEOUT_OR_UNKNOWN -> {
                String reason =
                        (queryResult.message() != null && !queryResult.message().isBlank())
                                ? queryResult.message()
                                : "Outcome still uncertain on retry #" + attemptNumber;

                if (attemptNumber >= retryPolicy.getMaxAttempts()) {
                    paymentLifecycleService.markUnknown(
                            paymentId,
                            customerId,
                            reason,
                            null,
                            attemptTime
                    );

                    paymentLifecycleService.escalateUnknownToReconciliation(
                            paymentId,
                            customerId,
                            "Maximum retry limit (" + retryPolicy.getMaxAttempts()
                                    + ") reached; " + reason
                    );

                    log.warn(
                            "Retry #{} reached max limit ({}) for paymentId={} ref={}; keeping UNKNOWN and escalating",
                            attemptNumber,
                            retryPolicy.getMaxAttempts(),
                            paymentId,
                            payment.getPaymentReference()
                    );

                    yield RetryExecutionOutcome.ESCALATED_MAX_RETRIES;
                }

                Instant nextRetryAt = retryPolicy.nextRetryTime(attemptNumber, attemptTime);

                paymentLifecycleService.markUnknown(
                        paymentId,
                        customerId,
                        reason,
                        nextRetryAt,
                        attemptTime
                );

                log.info(
                        "Retry #{} kept paymentId={} ref={} UNKNOWN; nextRetryAt={}",
                        attemptNumber,
                        paymentId,
                        payment.getPaymentReference(),
                        nextRetryAt
                );

                yield RetryExecutionOutcome.STILL_UNKNOWN_RESCHEDULED;
            }
        };
    }

    private BillerPaymentResult queryStatusSafely(Payment payment, String billerCode) {
        try {
            BillerPaymentResult result = billerGateway.queryPaymentStatus(
                    billerCode,
                    payment.getPaymentReference(),
                    payment.getBillerReference()
            );

            if (result == null || result.outcome() == null) {
                return BillerPaymentResult.timeoutOrUnknown(
                        payment.getBillerReference(),
                        "Empty status response from biller gateway"
                );
            }

            return result;

        } catch (RuntimeException ex) {
            log.warn(
                    "Status inquiry failed for paymentId={} ref={}: {}",
                    payment.getPaymentId(),
                    payment.getPaymentReference(),
                    ex.getMessage()
            );

            return BillerPaymentResult.timeoutOrUnknown(
                    payment.getBillerReference(),
                    "Status inquiry exception: " + ex.getMessage()
            );
        }
    }

    private void publishStatusEvent(
            Payment payment,
            PaymentStatus oldStatus,
            String reason
    ) {
        eventPublisher.publishEvent(new PaymentStatusChangedEvent(
                payment.getPaymentId(),
                payment.getPaymentReference(),
                payment.getCustomerId(),
                oldStatus,
                payment.getStatus(),
                payment.getTotalAmount(),
                payment.getBillerReference(),
                reason,
                clock.instant()
        ));
    }
}
