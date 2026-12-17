package com.paylink.paylink.payment.service;

import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.biller.dto.BillerDtos.PaymentEligibilityResponse;
import com.paylink.paylink.biller.service.BillerCatalogService;
import com.paylink.paylink.common.exception.IdempotencyConflictException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.PayLinkException;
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
import com.paylink.paylink.payment.fraud.FraudCheckContext;
import com.paylink.paylink.payment.fraud.FraudCheckService;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentRequest;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeQuoteResponse;
import com.paylink.paylink.pricing.service.FeeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Coordinates end-to-end customer bill payment processing across Biller Catalog, Fees,
 * Fraud Checks, Wallet holds/settlements/releases, Biller Integration, and lifecycle events.
 */
@Service
public class PaymentProcessingService {

	private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;
	private static final long INITIAL_RETRY_DELAY_MINUTES = 1L;

	private final AccountService accountService;
	private final BillerCatalogService billerCatalogService;
	private final FeeService feeService;
	private final FraudCheckService fraudCheckService;
	private final PaymentLifecycleService paymentLifecycleService;
	private final BillerIntegrationGateway billerGateway;
	private final PaymentRepository paymentRepository;
	private final IdempotencyService idempotencyService;
	private final ApplicationEventPublisher eventPublisher;
	private final Clock clock;

	@Autowired
	public PaymentProcessingService(
			AccountService accountService,
			BillerCatalogService billerCatalogService,
			FeeService feeService,
			FraudCheckService fraudCheckService,
			PaymentLifecycleService paymentLifecycleService,
			BillerIntegrationGateway billerGateway,
			PaymentRepository paymentRepository,
			IdempotencyService idempotencyService,
			ApplicationEventPublisher eventPublisher
	) {
		this(
				accountService,
				billerCatalogService,
				feeService,
				fraudCheckService,
				paymentLifecycleService,
				billerGateway,
				paymentRepository,
				idempotencyService,
				eventPublisher,
				Clock.systemUTC()
		);
	}

	public PaymentProcessingService(
			AccountService accountService,
			BillerCatalogService billerCatalogService,
			FeeService feeService,
			FraudCheckService fraudCheckService,
			PaymentLifecycleService paymentLifecycleService,
			BillerIntegrationGateway billerGateway,
			PaymentRepository paymentRepository,
			IdempotencyService idempotencyService,
			ApplicationEventPublisher eventPublisher,
			Clock clock
	) {
		this.accountService = accountService;
		this.billerCatalogService = billerCatalogService;
		this.feeService = feeService;
		this.fraudCheckService = fraudCheckService;
		this.paymentLifecycleService = paymentLifecycleService;
		this.billerGateway = billerGateway;
		this.paymentRepository = paymentRepository;
		this.idempotencyService = idempotencyService;
		this.eventPublisher = eventPublisher;
		this.clock = clock;
	}

	/**
	 * Executes the full bill payment workflow without holding DB locks during the external biller call.
	 */
	public PaymentResponse processPayment(UUID customerId, CreatePaymentRequest request, String idempotencyKey) {
        if (customerId == null) {
                throw new InvalidOperationException("Customer ID is required");
        }
        if (request == null) {
                throw new InvalidOperationException("Payment request is required");
        }

        idempotencyService.requireValidKey(idempotencyKey);
        String trimmedKey = idempotencyKey.trim();
        if (trimmedKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
                throw new InvalidOperationException("Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }

        String canonicalPayload = buildCanonicalPayload(request);
        String requestHash = idempotencyService.hashRequest("PROCESS_PAYMENT", customerId, canonicalPayload);

        // Return an existing payment before performing any financial side effects.
        Optional<Payment> existing = paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, trimmedKey);
        if (existing.isPresent()) {
                Payment prior = existing.get();
                if (prior.getRequestHash() == null || !prior.getRequestHash().equalsIgnoreCase(requestHash)) {
                        throw new IdempotencyConflictException(
                                        "Idempotency-Key already used for a different payment request");
                }
                return toPaymentResponse(prior);
        }

        // 1-2. Validate customer account status
        accountService.requireActiveUser(customerId);

        // 3-5. Validate biller, service, required fields, and amount
        Map<String, String> inputs = request.inputs() != null ? request.inputs() : Map.of();
        PaymentEligibilityResponse eligibility = billerCatalogService.validateServiceForPayment(
                        request.billerId(), request.serviceId(), request.amount(), inputs
        );

        // 6-7. Calculate fee and total amount
        FeeQuoteResponse quote = feeService.calculateFee(
                        eligibility.serviceCategory(), request.amount(), request.promoCode()
        );

        // 8. Execute pre-payment fraud checks
       fraudCheckService.checkPayment(new FraudCheckContext(
        customerId, request.billerId(), request.serviceId(),
        quote.baseAmount(), quote.totalAmount(), inputs, trimmedKey
));

        // 9. Create or claim the payment. The database unique constraint arbitrates concurrent requests.
        PaymentCreationResult creation;
        try {
                creation = paymentLifecycleService.createPayment(
                                customerId, request.billerId(), request.serviceId(),
                                quote.baseAmount(), quote.finalFee(), trimmedKey, requestHash
                );
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                // The competing insert has rolled back before control reaches this catch block.
                Payment winner = paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, trimmedKey)
                                .orElseThrow(() -> ex);

                if (winner.getRequestHash() == null || !winner.getRequestHash().equalsIgnoreCase(requestHash)) {
                        throw new IdempotencyConflictException(
                                        "Idempotency-Key already used for a different payment request");
                }
                return toPaymentResponse(winner);
        }

        Payment payment = creation.payment();

        // A replay must never repeat wallet or biller operations.
        if (!creation.created()) {
                return toPaymentResponse(payment);
        }

        publishStatusEvent(payment, null, "Payment initiated");

        // 10-11. Hold total amount in Wallet; reject cleanly if hold fails
        try {
                payment = paymentLifecycleService.holdFunds(payment.getPaymentId(), customerId);
                publishStatusEvent(payment, PaymentStatus.INITIATED, "Funds reserved in wallet");
        } catch (PayLinkException ex) {
                payment = paymentLifecycleService.markRejected(payment.getPaymentId(), customerId, ex.getMessage());
                publishStatusEvent(payment, PaymentStatus.INITIATED, ex.getMessage());
                throw ex;
        }

        // 12. Transition to SENT_TO_BILLER and invoke the biller outside the database transaction
        payment = paymentLifecycleService.markSentToBiller(payment.getPaymentId(), customerId, null);
        publishStatusEvent(payment, PaymentStatus.FUNDS_HELD, "Dispatched to biller");

        BillerPaymentResult billerResult = dispatchToBillerSafely(payment, eligibility, inputs);

        // 13-15. Resolve outcome and coordinate wallet settlement/release/retention
        switch (billerResult.outcome()) {
                case SUCCEEDED -> {
                        payment = paymentLifecycleService.markCompleted(
                                        payment.getPaymentId(), customerId, billerResult.billerReference()
                        );
                        publishStatusEvent(payment, PaymentStatus.SENT_TO_BILLER, "Biller confirmed payment completed");
                }
                case FAILED -> {
                        String reason = (billerResult.message() != null && !billerResult.message().isBlank())
                                        ? billerResult.message() : "Biller rejected payment";
                        payment = paymentLifecycleService.markFailed(payment.getPaymentId(), customerId, reason);
                        publishStatusEvent(payment, PaymentStatus.SENT_TO_BILLER, reason);

                        payment = paymentLifecycleService.refundFailedPayment(payment.getPaymentId(), customerId, reason);
                        publishStatusEvent(payment, PaymentStatus.FAILED, "Held funds released after biller failure");
                }
				case TIMEOUT_OR_UNKNOWN -> {
					String reason = (billerResult.message() != null && !billerResult.message().isBlank())
							? billerResult.message() : "Biller timeout or uncertain response";
					Instant nextRetryAt = clock.instant().plus(INITIAL_RETRY_DELAY_MINUTES, ChronoUnit.MINUTES);
					payment = paymentLifecycleService.markUnknown(payment.getPaymentId(), customerId, reason, nextRetryAt);
					publishStatusEvent(payment, PaymentStatus.SENT_TO_BILLER,
							"Payment is still being processed (" + reason + ")");
				}
        }

        return toPaymentResponse(payment);
}

	@Transactional(readOnly = true)
	public PaymentResponse getPaymentById(UUID paymentId, AuthenticatedActor actor) {
		Payment payment = paymentLifecycleService.getPayment(paymentId);
		assertCanViewPayment(payment, actor);
		return toPaymentResponse(payment);
	}

	@Transactional(readOnly = true)
	public PaymentResponse getPaymentByReference(String paymentReference, AuthenticatedActor actor) {
		if (paymentReference == null || paymentReference.isBlank()) {
			throw new InvalidOperationException("Payment reference is required");
		}
		Payment payment = paymentRepository.findByPaymentReference(paymentReference.trim())
				.orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentReference));
		assertCanViewPayment(payment, actor);
		return toPaymentResponse(payment);
	}

	@Transactional(readOnly = true)
	public List<PaymentResponse> getCustomerPayments(UUID customerId) {
		return paymentRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
				.map(this::toPaymentResponse)
				.toList();
	}

	@Transactional(readOnly = true)
	public List<PaymentStatusHistoryResponse> getPaymentHistory(UUID paymentId, AuthenticatedActor actor) {
		Payment payment = paymentLifecycleService.getPayment(paymentId);
		assertCanViewPayment(payment, actor);
		return paymentLifecycleService.getStatusHistory(paymentId).stream()
				.map(this::toHistoryResponse)
				.toList();
	}

	private BillerPaymentResult dispatchToBillerSafely(
			Payment payment,
			PaymentEligibilityResponse eligibility,
			Map<String, String> inputs
	) {
		try {
			BillerPaymentResult result = billerGateway.submitPayment(new BillerPaymentRequest(
					payment.getPaymentId(),
					payment.getPaymentReference(),
					payment.getBillerId(),
					eligibility.billerCode(),
					payment.getServiceId(),
					eligibility.serviceCode(),
					eligibility.serviceCategory(),
					payment.getAmount(),
					inputs
			));
			if (result == null || result.outcome() == null) {
				return BillerPaymentResult.timeoutOrUnknown(null, "Empty response from biller gateway");
			}
			return result;
		} catch (Exception ex) {
			return BillerPaymentResult.timeoutOrUnknown(null, "Biller gateway timeout or error: " + ex.getMessage());
		}
	}

	private void publishStatusEvent(Payment payment, PaymentStatus oldStatus, String reason) {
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

	private void assertCanViewPayment(Payment payment, AuthenticatedActor actor) {
		if (actor.hasRole("CUSTOMER") && !payment.getCustomerId().equals(actor.userId())) {
			throw new AccessDeniedException("You do not have permission to view this payment");
		}
	}

	private String buildCanonicalPayload(CreatePaymentRequest request) {
		String promo = request.promoCode() != null ? request.promoCode().trim().toUpperCase() : "";
		TreeMap<String, String> sortedInputs = new TreeMap<>();
		if (request.inputs() != null) {
			request.inputs().forEach((k, v) -> sortedInputs.put(k, v != null ? v.trim() : ""));
		}
		return request.billerId() + "|" + request.serviceId() + "|" + request.amount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + "|" + promo + "|" + sortedInputs;
	}

	private PaymentResponse toPaymentResponse(Payment p) {
		return new PaymentResponse(
				p.getPaymentId(),
				p.getPaymentReference(),
				p.getCustomerId(),
				p.getWalletId(),
				p.getBillerId(),
				p.getServiceId(),
				p.getAmount(),
				p.getFeeAmount(),
				p.getTotalAmount(),
				p.getStatus(),
				p.getBillerReference(),
				p.getFailureReason(),
				p.isFundsHeld(),
				p.getRetryCount(),
				p.getCreatedAt(),
				p.getUpdatedAt(),
				resolveStatusMessage(p),
				p.getTimedOutAt(),
				p.getNextRetryAt(),
				p.isReconciliationRequired()
		);
	}

	private String resolveStatusMessage(Payment p) {
		return switch (p.getStatus()) {
			case UNKNOWN -> p.isReconciliationRequired()
					? "Payment is still being verified and has been escalated for reconciliation. Held funds remain protected."
					: "Payment is still being processed. Held funds remain reserved while we confirm the outcome with the biller.";
			case COMPLETED -> "Payment completed successfully.";
			case FAILED -> "Payment failed. Held funds are being released to your wallet.";
			case REFUNDED -> "Payment refunded. Funds are available in your wallet.";
			case REJECTED -> "Payment request was rejected.";
			default -> "Payment is being processed.";
		};
	}

	private PaymentStatusHistoryResponse toHistoryResponse(PaymentStatusHistory h) {
		return new PaymentStatusHistoryResponse(
				h.getHistoryId(),
				h.getPaymentId(),
				h.getOldStatus(),
				h.getNewStatus(),
				h.getReason(),
				h.getActorUserId(),
				h.getCorrelationId(),
				h.getChangedAt()
		);
	}
}
