package com.paylink.paylink.account.dto;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.security.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {

	private AuthDtos() {
	}

	public record RegisterRequest(
			@NotBlank(message = "Full name is required")
			@Size(max = 150)
			String fullName,
			@NotBlank(message = "Phone number is required")
			@Size(max = 30)
			String phoneNumber,
			@NotBlank(message = "Email is required")
			@Email(message = "Email must be valid")
			@Size(max = 150)
			String email,
			@NotBlank(message = "Password is required")
			@Size(min = 6, max = 100, message = "Password must be between 6 and 100 characters")
			String password
	) {
	}

	public record LoginRequest(
			@NotBlank(message = "Email is required")
			@Email(message = "Email must be valid")
			String email,
			@NotBlank(message = "Password is required")
			String password
	) {
	}

	public record AuthResponse(
			UUID userId,
			String fullName,
			String email,
			Role role,
			AccountStatus status,
			VerificationLevel verificationLevel,
			String token
	) {
	}
}
