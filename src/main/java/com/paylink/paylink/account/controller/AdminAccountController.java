package com.paylink.paylink.account.controller;

import com.paylink.paylink.account.dto.AccountDtos.AgentSummaryResponse;
import com.paylink.paylink.account.dto.AccountDtos.CreateAgentRequest;
import com.paylink.paylink.account.dto.AccountDtos.TierLimitResponse;
import com.paylink.paylink.account.dto.AccountDtos.UpdateAgentLimitRequest;
import com.paylink.paylink.account.dto.AccountDtos.UpdateTierLimitRequest;
import com.paylink.paylink.account.dto.AccountDtos.VerificationDecisionRequest;
import com.paylink.paylink.account.dto.AccountDtos.VerificationRequestResponse;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.entity.VerificationRequestStatus;
import com.paylink.paylink.account.service.AccountLimitService;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.account.service.VerificationService;
import com.paylink.paylink.common.security.CurrentActorProvider;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Admin endpoints for agent onboarding, verification decisions, and dynamic limit configuration.
 */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAccountController {

	private final AccountService accountService;
	private final VerificationService verificationService;
	private final AccountLimitService accountLimitService;
	private final CurrentActorProvider currentActorProvider;

	public AdminAccountController(
			AccountService accountService,
			VerificationService verificationService,
			AccountLimitService accountLimitService,
			CurrentActorProvider currentActorProvider
	) {
		this.accountService = accountService;
		this.verificationService = verificationService;
		this.accountLimitService = accountLimitService;
		this.currentActorProvider = currentActorProvider;
	}

	@PostMapping("/agents")
	public ResponseEntity<AgentSummaryResponse> createAgent(@Valid @RequestBody CreateAgentRequest request) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.status(HttpStatus.CREATED).body(accountService.createAgent(request, adminId));
	}

	@GetMapping("/verification-requests")
	public ResponseEntity<List<VerificationRequestResponse>> listVerificationRequests(
			@RequestParam(required = false) VerificationRequestStatus status
	) {
		return ResponseEntity.ok(verificationService.listRequestsByStatus(status));
	}

	@PostMapping("/verification-requests/{requestId}/approve")
	public ResponseEntity<VerificationRequestResponse> approveVerification(@PathVariable UUID requestId) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(verificationService.approveRequest(requestId, adminId));
	}

	@PostMapping("/verification-requests/{requestId}/reject")
	public ResponseEntity<VerificationRequestResponse> rejectVerification(
			@PathVariable UUID requestId,
			@Valid @RequestBody(required = false) VerificationDecisionRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		String reason = request != null ? request.reason() : null;
		return ResponseEntity.ok(verificationService.rejectRequest(requestId, adminId, reason));
	}

	@GetMapping("/limits/tiers")
	public ResponseEntity<List<TierLimitResponse>> listTierLimits() {
		return ResponseEntity.ok(accountLimitService.getAllTierLimits());
	}

	@PutMapping("/limits/tiers/{level}")
	public ResponseEntity<TierLimitResponse> updateTierLimit(
			@PathVariable VerificationLevel level,
			@Valid @RequestBody UpdateTierLimitRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(accountLimitService.updateTierLimit(level, request, adminId));
	}

	@PutMapping("/agents/{agentId}/limits")
	public ResponseEntity<AgentSummaryResponse> updateAgentDailyLimit(
			@PathVariable UUID agentId,
			@Valid @RequestBody UpdateAgentLimitRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(accountLimitService.updateAgentDailyLimit(agentId, request.dailyLimit(), adminId));
	}
}
