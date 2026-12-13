package com.paylink.paylink.wallet.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.wallet.dto.WalletDtos.AgentCashRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.LedgerEntryResponse;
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
 * Agent electronic float, Cash-In, and Cash-Out endpoints.
 */
@RestController
@RequestMapping("/api/agents/wallet")
@PreAuthorize("hasRole('AGENT')")
public class AgentWalletController {

	private final WalletService walletService;
	private final CurrentActorProvider currentActorProvider;

	public AgentWalletController(WalletService walletService, CurrentActorProvider currentActorProvider) {
		this.walletService = walletService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping("/float")
	public ResponseEntity<WalletBalanceResponse> getFloatBalance() {
		UUID agentId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.getBalance(agentId, WalletType.AGENT_FLOAT));
	}

	@GetMapping("/float/ledger")
	public ResponseEntity<List<LedgerEntryResponse>> getFloatLedger() {
		UUID agentId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.getLedgerHistory(agentId, WalletType.AGENT_FLOAT));
	}

	@PostMapping("/float/top-up")
	public ResponseEntity<WalletOperationResponse> topUpFloat(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody TopUpRequest request
	) {
		UUID agentId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.topUpAgentFloat(agentId, request, idempotencyKey));
	}

	@PostMapping("/cash-in")
	public ResponseEntity<WalletOperationResponse> cashIn(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody AgentCashRequest request
	) {
		UUID agentId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.agentCashIn(agentId, request, idempotencyKey));
	}

	@PostMapping("/cash-out")
	public ResponseEntity<WalletOperationResponse> cashOut(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody AgentCashRequest request
	) {
		UUID agentId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(walletService.agentCashOut(agentId, request, idempotencyKey));
	}
}
