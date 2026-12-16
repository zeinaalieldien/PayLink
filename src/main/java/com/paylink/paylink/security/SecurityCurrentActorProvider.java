package com.paylink.paylink.security;

import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.security.CurrentActorProvider;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Spring Security implementation of CurrentActorProvider reading from SecurityContextHolder.
 */
@Component
public class SecurityCurrentActorProvider implements CurrentActorProvider {

	@Override
	public Optional<AuthenticatedActor> getCurrentActor() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()) {
			return Optional.empty();
		}
		Object principal = authentication.getPrincipal();
		if (principal instanceof AuthenticatedActor actor) {
			return Optional.of(actor);
		}
		return Optional.empty();
	}

	@Override
	public AuthenticatedActor requireCurrentActor() {
		return getCurrentActor()
				.orElseThrow(() -> new InsufficientAuthenticationException("Authenticated PayLink actor is required"));
	}
}
