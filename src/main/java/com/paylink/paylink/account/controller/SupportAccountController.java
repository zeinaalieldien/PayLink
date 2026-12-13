package com.paylink.paylink.account.controller;

import com.paylink.paylink.account.dto.AccountDtos.AccountStatusChangeRequest;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.common.security.CurrentActorProvider;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Support and Admin endpoints to block or unblock customer/agent accounts.
 */
@RestController
@RequestMapping("/api/support/accounts")
@PreAuthorize("hasAnyRole('SUPPORT', 'ADMIN')")
public class SupportAccountController {

	private final AccountService accountService;
	private final CurrentActorProvider currentActorProvider;

	public SupportAccountController(AccountService accountService, CurrentActorProvider currentActorProvider) {
		this.accountService = accountService;
		this.currentActorProvider = currentActorProvider;
	}

	@PatchMapping("/{userId}/block")
	public ResponseEntity<Void> blockAccount(
			@PathVariable UUID userId,
			@Valid @RequestBody(required = false) AccountStatusChangeRequest request
	) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		String reason = request != null ? request.reason() : null;
		accountService.blockAccount(userId, actorId, reason);
		return ResponseEntity.noContent().build();
	}

	@PatchMapping("/{userId}/unblock")
	public ResponseEntity<Void> unblockAccount(
			@PathVariable UUID userId,
			@Valid @RequestBody(required = false) AccountStatusChangeRequest request
	) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		String reason = request != null ? request.reason() : null;
		accountService.unblockAccount(userId, actorId, reason);
		return ResponseEntity.noContent().build();
	}
}
