package com.paylink.paylink.payment.controller;

import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.payment.dto.PaymentDtos.CreatePaymentRequest;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentResponse;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentStatusHistoryResponse;
import com.paylink.paylink.payment.service.PaymentProcessingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Customer and operations endpoints for bill payment processing and payment history queries (FR-9, FR-10, FR-11).
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

	private final PaymentProcessingService paymentProcessingService;
	private final CurrentActorProvider currentActorProvider;

	public PaymentController(
			PaymentProcessingService paymentProcessingService,
			CurrentActorProvider currentActorProvider
	) {
		this.paymentProcessingService = paymentProcessingService;
		this.currentActorProvider = currentActorProvider;
	}

	@PostMapping
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<PaymentResponse> createPayment(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody CreatePaymentRequest request
	) {
		UUID customerId = currentActorProvider.requireCurrentActor().userId();
		PaymentResponse response = paymentProcessingService.processPayment(customerId, request, idempotencyKey);
		return ResponseEntity.status(HttpStatus.CREATED).body(response);
	}

	@GetMapping
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<List<PaymentResponse>> listMyPayments() {
		UUID customerId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(paymentProcessingService.getCustomerPayments(customerId));
	}

	@GetMapping("/{paymentId}")
	@PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT', 'SUPPORT', 'ADMIN', 'REGULATOR')")
	public ResponseEntity<PaymentResponse> getPaymentById(@PathVariable UUID paymentId) {
		AuthenticatedActor actor = currentActorProvider.requireCurrentActor();
		return ResponseEntity.ok(paymentProcessingService.getPaymentById(paymentId, actor));
	}

	@GetMapping("/reference/{paymentReference}")
	@PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT', 'SUPPORT', 'ADMIN', 'REGULATOR')")
	public ResponseEntity<PaymentResponse> getPaymentByReference(@PathVariable String paymentReference) {
		AuthenticatedActor actor = currentActorProvider.requireCurrentActor();
		return ResponseEntity.ok(paymentProcessingService.getPaymentByReference(paymentReference, actor));
	}

	@GetMapping("/{paymentId}/history")
	@PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT', 'SUPPORT', 'ADMIN', 'REGULATOR')")
	public ResponseEntity<List<PaymentStatusHistoryResponse>> getPaymentHistory(@PathVariable UUID paymentId) {
		AuthenticatedActor actor = currentActorProvider.requireCurrentActor();
		return ResponseEntity.ok(paymentProcessingService.getPaymentHistory(paymentId, actor));
	}
}
