package com.paylink.paylink.account.controller;

import com.paylink.paylink.account.dto.AccountDtos.AccountProfileResponse;
import com.paylink.paylink.account.dto.AccountDtos.VerificationRequestResponse;
import com.paylink.paylink.account.dto.AccountDtos.VerificationUpgradeRequest;
import com.paylink.paylink.account.service.AccountService;
import com.paylink.paylink.account.service.VerificationService;
import com.paylink.paylink.common.security.CurrentActorProvider;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Self-service account profile and customer verification upgrade endpoints.
 */
@RestController
@RequestMapping("/api/accounts")
public class AccountController {

	private final AccountService accountService;
	private final VerificationService verificationService;
	private final CurrentActorProvider currentActorProvider;

	public AccountController(
			AccountService accountService,
			VerificationService verificationService,
			CurrentActorProvider currentActorProvider
	) {
		this.accountService = accountService;
		this.verificationService = verificationService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping("/me")
	@PreAuthorize("isAuthenticated()")
	public ResponseEntity<AccountProfileResponse> getMyProfile() {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(accountService.getAccountProfile(userId));
	}

	@PostMapping("/me/verification-requests")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<VerificationRequestResponse> submitVerificationUpgrade(
			@Valid @RequestBody(required = false) VerificationUpgradeRequest request
	) {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(verificationService.submitUpgradeRequest(userId, request));
	}

	@GetMapping("/me/verification-requests")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<List<VerificationRequestResponse>> getMyVerificationRequests() {
		UUID userId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(verificationService.listRequestsForCustomer(userId));
	}
}
