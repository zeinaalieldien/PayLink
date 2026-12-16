package com.paylink.paylink.account.controller;

import com.paylink.paylink.account.dto.AuthDtos.AuthResponse;
import com.paylink.paylink.account.dto.AuthDtos.LoginRequest;
import com.paylink.paylink.account.dto.AuthDtos.RegisterRequest;
import com.paylink.paylink.account.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer registration and login endpoints using existing role-based JWT security.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AccountService accountService;

	public AuthController(AccountService accountService) {
		this.accountService = accountService;
	}

	@PostMapping("/register")
	public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(accountService.registerCustomer(request));
	}

	@PostMapping("/login")
	public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
		return ResponseEntity.ok(accountService.login(request));
	}
}
