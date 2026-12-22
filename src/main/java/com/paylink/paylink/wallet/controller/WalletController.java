package com.paylink.paylink.wallet.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.HoldResolutionRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.LedgerEntryResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.P2PTransferRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletOperationResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Customer wallet balance, ledger history, top-up, P2P, and hold lifecycle endpoints.
 */
@RestController //take requests and give response "spring rest controller"
@RequestMapping("/api/wallets")
public class WalletController {

	private final WalletService walletService;
	private final CurrentActorProvider currentActorProvider; //who is creating the request

	public WalletController(WalletService walletService, CurrentActorProvider currentActorProvider) {
		this.walletService = walletService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping("/me")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<WalletBalanceResponse> getMyBalance() {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.getBalance(userId, WalletType.CUSTOMER));
	}

	@GetMapping("/me/ledger")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<List<LedgerEntryResponse>> getMyLedger() {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.getLedgerHistory(userId, WalletType.CUSTOMER));
	}

	@PostMapping("/me/top-up")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<WalletOperationResponse> topUp(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody TopUpRequest request
	) {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.topUpCustomer(userId, request, idempotencyKey));
	}

	@PostMapping("/transfers")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<WalletOperationResponse> transferP2P(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody P2PTransferRequest request
	) {
		UUID senderId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.transferP2P(senderId, request, idempotencyKey));
	}

	@PostMapping("/me/holds")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<WalletOperationResponse> holdFunds(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody HoldRequest request
	) {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.holdFunds(userId, request, idempotencyKey));
	}

	@PostMapping("/holds/release")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
	public ResponseEntity<WalletOperationResponse> releaseHold(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody HoldResolutionRequest request
	) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.releaseHold(actorId, request, idempotencyKey));
	}

	@PostMapping("/holds/settle")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<WalletOperationResponse> settleHold(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody HoldResolutionRequest request
	) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.settleHold(actorId, request, idempotencyKey));
	}
}
