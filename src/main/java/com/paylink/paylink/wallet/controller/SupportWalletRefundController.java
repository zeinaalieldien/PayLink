package com.paylink.paylink.wallet.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.wallet.dto.WalletDtos.SupportRefundRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.service.WalletService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Support-approved refund endpoint for settled/completed transactions.
 */
@RestController
@RequestMapping("/api/support/wallet-refunds")
@PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
public class SupportWalletRefundController {

	private final WalletService walletService;
	private final CurrentActorProvider currentActorProvider;

	public SupportWalletRefundController(WalletService walletService, CurrentActorProvider currentActorProvider) {
		this.walletService = walletService;
		this.currentActorProvider = currentActorProvider;
	}

	@PostMapping
	public ResponseEntity<WalletOperationResponse> refundSettled(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody SupportRefundRequest request
	) {
		UUID supportActorId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.refundSettled(supportActorId, request, idempotencyKey));
	}
}
