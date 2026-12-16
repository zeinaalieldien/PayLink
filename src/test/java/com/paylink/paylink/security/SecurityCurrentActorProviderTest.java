package com.paylink.paylink.security;

import com.paylink.paylink.common.security.AuthenticatedActor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityCurrentActorProviderTest {

	private final SecurityCurrentActorProvider provider = new SecurityCurrentActorProvider();

	@AfterEach
	void clearSecurityContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void returnsEmptyWhenUnauthenticated() {
		assertThat(provider.getCurrentActor()).isEmpty();
		assertThatThrownBy(provider::requireCurrentActor)
				.isInstanceOf(InsufficientAuthenticationException.class);
	}

	@Test
	void returnsAuthenticatedActorWhenPresentInContext() {
		AuthenticatedActor actor = new AuthenticatedActor(
				UUID.randomUUID(),
				"user@paylink.eg",
				Role.CUSTOMER.name()
		);
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(actor, null, List.of())
		);

		assertThat(provider.getCurrentActor()).contains(actor);
		assertThat(provider.requireCurrentActor()).isEqualTo(actor);
		assertThat(actor.hasRole("customer")).isTrue();
		assertThat(actor.hasRole("admin")).isFalse();
	}
}
