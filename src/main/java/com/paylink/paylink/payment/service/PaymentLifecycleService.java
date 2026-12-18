
package com.paylink.paylink.payment.service;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.IdempotencyConflictException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.entity.PaymentStatusHistory;
import com.paylink.paylink.payment.exception.InvalidPaymentTransitionException;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldResolutionRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.SupportRefundRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.service.WalletService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Coordinates payment creation, lifecycle transitions, wallet hold/settle/release operations,
 * and immutable transition history logging without repeating financial operations on duplicate updates.
 */
@Service
public class PaymentLifecycleService {

    private final PaymentRepository paymentRepository;
    private final PaymentStatusHistoryRepository historyRepository;
    private final WalletService walletService;
    private final AuditService auditService;
    private final Clock clock;

    @Autowired
    public PaymentLifecycleService(
            PaymentRepository paymentRepository,
            PaymentStatusHistoryRepository historyRepository,
            WalletService walletService,
            AuditService auditService
    ) {
        this(paymentRepository, historyRepository, walletService, auditService, Clock.systemUTC());
    }

    public PaymentLifecycleService(
            PaymentRepository paymentRepository,
            PaymentStatusHistoryRepository historyRepository,
            WalletService walletService,
            AuditService auditService,
            Clock clock
    ) {
        this.paymentRepository = paymentRepository;
        this.historyRepository = historyRepository;
        this.walletService = walletService;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional
    public PaymentCreationResult createPayment(
            UUID customerId,
            UUID billerId,
            UUID serviceId,
            BigDecimal amount,
            BigDecimal feeAmount,
            String idempotencyKey,
            String requestHash
    ) {
        if (customerId == null) {
            throw new InvalidOperationException("Customer ID is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidOperationException("Idempotency-Key is required");
        }
        if (requestHash == null || !requestHash.matches("[a-fA-F0-9]{64}")) {
            throw new InvalidOperationException("A valid SHA-256 request hash is required");
        }

        String trimmedKey = idempotencyKey.trim();

        Optional<Payment> existing =
                paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, trimmedKey);

        if (existing.isPresent()) {
            Payment prior = existing.get();

            if (prior.getRequestHash() == null
                    || !prior.getRequestHash().equalsIgnoreCase(requestHash)) {
                throw new IdempotencyConflictException(
                        "Idempotency-Key already used for a different payment request");
            }

            return new PaymentCreationResult(prior, false);
        }

        Payment payment = Payment.create(
                customerId, billerId, serviceId, amount, feeAmount, trimmedKey, requestHash
        );

        Payment saved = paymentRepository.saveAndFlush(payment);

        recordHistory(saved.getPaymentId(), null, PaymentStatus.INITIATED,
                "Payment initiated", customerId);

        auditService.record(
                customerId,
                "PAYMENT_INITIATED",
                "PAYMENT",
                saved.getPaymentId().toString(),
                "Created payment " + saved.getPaymentReference() + " total=" + saved.getTotalAmount()
        );

        return new PaymentCreationResult(saved, true);
    }

    @Transactional
    public Payment holdFunds(UUID paymentId, UUID actorUserId) {
        Payment payment = findPaymentOrThrow(paymentId);
        if (payment.getStatus() == PaymentStatus.FUNDS_HELD || payment.getHoldTransactionId() != null) {
            return payment;
        }
        requireAllowedTransition(payment, PaymentStatus.FUNDS_HELD);

        WalletOperationResponse holdOp = walletService.holdFunds(
                payment.getCustomerId(),
                new HoldRequest(payment.getTotalAmount(), payment.getPaymentReference()),
                "pay-hold:" + payment.getIdempotencyKey()
        );

        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markFundsHeld(holdOp.sourceWalletId(), holdOp.transactionId())) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.FUNDS_HELD,
                    "Funds held in wallet tx=" + holdOp.transactionId(), actorUserId);
            auditService.record(actorUserId, "PAYMENT_FUNDS_HELD", "PAYMENT",
                    saved.getPaymentId().toString(), "Held " + saved.getTotalAmount());
            return saved;
        }
        return payment;
    }

    @Transactional
    public Payment markSentToBiller(UUID paymentId, UUID actorUserId, String billerReference) {
        Payment payment = findPaymentOrThrow(paymentId);
        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markSentToBiller(billerReference)) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.SENT_TO_BILLER,
                    "Dispatched to biller", actorUserId);
            auditService.record(actorUserId, "PAYMENT_SENT_TO_BILLER", "PAYMENT",
                    saved.getPaymentId().toString(), "Dispatched ref=" + saved.getPaymentReference());
            return saved;
        }
        return payment;
    }

    @Transactional
    public Payment markCompleted(UUID paymentId, UUID actorUserId, String billerReference) {
        Payment payment = findPaymentOrThrow(paymentId);
        if (payment.getStatus() == PaymentStatus.COMPLETED || payment.getSettleTransactionId() != null) {
            return payment;
        }
        requireAllowedTransition(payment, PaymentStatus.COMPLETED);

        WalletOperationResponse settleOp = walletService.settleHoldWithFee(
                actorUserId,
                payment.getWalletId(),
                payment.getAmount(),
                payment.getFeeAmount(),
                payment.getPaymentReference(),
                "pay-settle:" + payment.getPaymentId()
        );

        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markCompleted(settleOp.transactionId(), billerReference)) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.COMPLETED,
                    "Biller confirmed payment completed", actorUserId);
            auditService.record(actorUserId, "PAYMENT_COMPLETED", "PAYMENT",
                    saved.getPaymentId().toString(),
                    "Settled principal=" + saved.getAmount() + ", fee=" + saved.getFeeAmount());
            return saved;
        }
        return payment;
    }

    @Transactional
    public Payment markFailed(UUID paymentId, UUID actorUserId, String reason) {
        Payment payment = findPaymentOrThrow(paymentId);
        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markFailed(reason)) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.FAILED, reason, actorUserId);
            auditService.record(actorUserId, "PAYMENT_FAILED", "PAYMENT",
                    saved.getPaymentId().toString(), "Failed: " + reason);
            return saved;
        }
        return payment;
    }

    /**
     * Resolves an asynchronous biller callback atomically.
     * Locks the payment and performs wallet settlement or release
     * in the same transaction as the payment status transition.
     */
    @Transactional
    public Payment resolveAsyncCallback(
            UUID paymentId,
            UUID actorUserId,
            String billerReference,
            String callbackStatus
    ) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Payment not found: " + paymentId)
                );

        // Ignore callbacks for payments already finalized.
        if (payment.getStatus() == PaymentStatus.COMPLETED
                || payment.getStatus() == PaymentStatus.FAILED
                || payment.getStatus() == PaymentStatus.REFUNDED
                || payment.getStatus() == PaymentStatus.REJECTED) {
            return payment;
        }

        // Only UNKNOWN and SENT_TO_BILLER payments can be resolved by callbacks.
        if (payment.getStatus() != PaymentStatus.UNKNOWN
                && payment.getStatus() != PaymentStatus.SENT_TO_BILLER) {
            return payment;
        }

        // Do not resolve while a scheduled status inquiry owns the retry lease.
        if (payment.getRetryLeaseUntil() != null
                && payment.getRetryLeaseUntil().isAfter(clock.instant())) {
            throw new IllegalStateException(
                    "Payment retry is currently in progress: " + paymentId
            );
        }

        if ("SUCCESS".equalsIgnoreCase(callbackStatus)) {
            return markCompleted(paymentId, actorUserId, billerReference);
        }

        if ("FAILED".equalsIgnoreCase(callbackStatus)) {
            String reason = "Biller async callback reported FAILED";

            markFailed(paymentId, actorUserId, reason);

            // If release fails, the transaction rolls back.
            return refundFailedPayment(paymentId, actorUserId, reason);
        }

        throw new IllegalArgumentException(
                "Unsupported callback status: " + callbackStatus
        );
    }

    @Transactional
    public Payment markUnknown(UUID paymentId, UUID actorUserId, String reason, Instant nextRetryAt) {
        return markUnknown(paymentId, actorUserId, reason, nextRetryAt, clock.instant());
    }

    @Transactional
    public Payment markUnknown(UUID paymentId, UUID actorUserId, String reason, Instant nextRetryAt, Instant occurredAt) {
        Payment payment = findPaymentOrThrow(paymentId);
        PaymentStatus oldStatus = payment.getStatus();
        boolean transitioned = payment.markUnknown(reason, nextRetryAt, occurredAt);
        Payment saved = paymentRepository.saveAndFlush(payment);

        if (transitioned) {
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.UNKNOWN,
                    reason != null ? reason : "Biller timeout or uncertain response", actorUserId);
            auditService.record(actorUserId, "PAYMENT_UNKNOWN", "PAYMENT",
                    saved.getPaymentId().toString(),
                    "Marked UNKNOWN; timedOutAt=" + saved.getTimedOutAt() + ", nextRetryAt=" + nextRetryAt + "; held funds retained");
        } else {
            auditService.record(actorUserId, "PAYMENT_RETRY_UNCERTAIN", "PAYMENT",
                    saved.getPaymentId().toString(),
                    "Retry #" + saved.getRetryCount() + " uncertain; nextRetryAt=" + nextRetryAt + "; reason=" + reason);
        }
        return saved;
    }

    @Transactional
    public Payment escalateUnknownToReconciliation(UUID paymentId, UUID actorUserId, String reason) {
        Payment payment = findPaymentOrThrow(paymentId);
        Instant now = clock.instant();
        payment.markEscalatedForReconciliation(reason, now);
        Payment saved = paymentRepository.saveAndFlush(payment);
        auditService.record(actorUserId, "PAYMENT_RETRY_ESCALATED", "PAYMENT",
                saved.getPaymentId().toString(),
                "Escalated UNKNOWN payment for reconciliation after retries=" + saved.getRetryCount() + "; reason=" + reason);
        return saved;
    }

    @Transactional
    public Payment markRejected(UUID paymentId, UUID actorUserId, String reason) {
        Payment payment = findPaymentOrThrow(paymentId);
        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markRejected(reason)) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.REJECTED, reason, actorUserId);
            auditService.record(actorUserId, "PAYMENT_REJECTED", "PAYMENT",
                    saved.getPaymentId().toString(), "Rejected: " + reason);
            return saved;
        }
        return payment;
    }

    /**
     * Releases held wallet funds for a FAILED payment and transitions it to REFUNDED only after release succeeds.
     */
    @Transactional
    public Payment refundFailedPayment(UUID paymentId, UUID actorUserId, String reason) {
        Payment payment = findPaymentOrThrow(paymentId);
        if (payment.getStatus() == PaymentStatus.REFUNDED || payment.getReleaseTransactionId() != null) {
            return payment;
        }
        if (payment.getStatus() != PaymentStatus.FAILED) {
            throw new InvalidPaymentTransitionException(
                    "Invalid payment status transition from " + payment.getStatus() + " to REFUNDED via hold release"
            );
        }

        WalletOperationResponse releaseOp = walletService.releaseHold(
                actorUserId,
                new HoldResolutionRequest(
                        payment.getWalletId(),
                        payment.getTotalAmount(),
                        payment.getPaymentReference(),
                        reason != null ? reason : "Payment failed"
                ),
                "pay-release:" + payment.getPaymentId()
        );

        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markRefundedAfterHoldRelease(releaseOp.transactionId())) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.REFUNDED,
                    "Held funds released tx=" + releaseOp.transactionId(), actorUserId);
            auditService.record(actorUserId, "PAYMENT_REFUNDED", "PAYMENT",
                    saved.getPaymentId().toString(), "Released held funds " + saved.getTotalAmount());
            return saved;
        }
        return payment;
    }

    /**
     * Issues a support-approved refund for a COMPLETED payment and transitions it to REFUNDED after confirmation.
     */
    @Transactional
    public Payment refundCompletedPayment(UUID paymentId, UUID supportActorId, String reason) {
        Payment payment = findPaymentOrThrow(paymentId);
        if (payment.getStatus() == PaymentStatus.REFUNDED || payment.getRefundTransactionId() != null) {
            return payment;
        }
        if (payment.getStatus() != PaymentStatus.COMPLETED) {
            throw new InvalidPaymentTransitionException(
                    "Invalid payment status transition from " + payment.getStatus() + " to REFUNDED via settlement refund"
            );
        }
        String normalizedReason = (reason == null || reason.isBlank()) ? "Support approved refund" : reason.trim();

        WalletOperationResponse refundOp = walletService.refundSettled(
                supportActorId,
                new SupportRefundRequest(
                        payment.getCustomerId(),
                        payment.getTotalAmount(),
                        payment.getPaymentReference(),
                        normalizedReason
                ),
                "pay-refund:" + payment.getPaymentId()
        );

        PaymentStatus oldStatus = payment.getStatus();
        if (payment.markRefundedAfterSettlement(refundOp.transactionId())) {
            Payment saved = paymentRepository.saveAndFlush(payment);
            recordHistory(saved.getPaymentId(), oldStatus, PaymentStatus.REFUNDED,
                    normalizedReason, supportActorId);
            auditService.record(supportActorId, "PAYMENT_SETTLED_REFUNDED", "PAYMENT",
                    saved.getPaymentId().toString(), "Refunded settled amount " + saved.getTotalAmount());
            return saved;
        }
        return payment;
    }

    @Transactional(readOnly = true)
    public Payment getPayment(UUID paymentId) {
        return findPaymentOrThrow(paymentId);
    }

    @Transactional(readOnly = true)
    public List<PaymentStatusHistory> getStatusHistory(UUID paymentId) {
        findPaymentOrThrow(paymentId);
        return historyRepository.findByPaymentIdOrderByChangedAtAsc(paymentId);
    }

    private void requireAllowedTransition(Payment payment, PaymentStatus targetStatus) {
        if (!payment.canTransitionTo(targetStatus)) {
            throw new InvalidPaymentTransitionException(
                    "Invalid payment status transition from " + payment.getStatus() + " to " + targetStatus
            );
        }
    }

    private Payment findPaymentOrThrow(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));
    }

    private void recordHistory(
            UUID paymentId,
            PaymentStatus oldStatus,
            PaymentStatus newStatus,
            String reason,
            UUID actorUserId
    ) {
        PaymentStatusHistory history = new PaymentStatusHistory();
        history.setPaymentId(paymentId);
        history.setOldStatus(oldStatus);
        history.setNewStatus(newStatus);
        history.setReason(reason);
        history.setActorUserId(actorUserId);
        history.setCorrelationId(CorrelationIdFilter.resolveOrGenerate(null));
        historyRepository.save(history);
    }
}
