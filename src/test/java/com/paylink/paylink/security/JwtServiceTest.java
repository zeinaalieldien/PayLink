package com.paylink.paylink.security;

import com.paylink.paylink.common.security.AuthenticatedActor;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

	private static final String TEST_SECRET =
			"cGF5bGluay10ZXN0LWp3dC1zZWNyZXQta2V5LWF0LWxlYXN0LTI1Ni1iaXRzLWxvbmc=";

	private final JwtProperties properties = new JwtProperties(TEST_SECRET, 60, "paylink");

	@Test
	void generatesAndParsesValidToken() {
		Clock fixedClock = Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC);
		JwtService jwtService = new JwtService(properties, fixedClock);
		UUID userId = UUID.randomUUID();
		AuthenticatedActor actor = new AuthenticatedActor(
				userId,
				"customer@paylink.eg",
				Role.CUSTOMER.name()
		);

		String token = jwtService.generateToken(actor);
		AuthenticatedActor parsed = jwtService.parseAndValidate(token);

		assertThat(parsed.userId()).isEqualTo(userId);
		assertThat(parsed.email()).isEqualTo("customer@paylink.eg");
		assertThat(parsed.role()).isEqualTo("CUSTOMER");
	}

	@Test
	void rejectsExpiredToken() {
		Instant issuedAt = Instant.parse("2026-12-13T12:00:00Z");
		JwtService issuingService = new JwtService(properties, Clock.fixed(issuedAt, ZoneOffset.UTC));
		AuthenticatedActor actor = new AuthenticatedActor(
				UUID.randomUUID(),
				"agent@paylink.eg",
				Role.AGENT.name()
		);
		String token = issuingService.generateToken(actor);

		Instant afterExpiry = issuedAt.plusSeconds(61 * 60L);
		JwtService verifyingService = new JwtService(properties, Clock.fixed(afterExpiry, ZoneOffset.UTC));

		assertThatThrownBy(() -> verifyingService.parseAndValidate(token))
				.isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsTamperedToken() {
		JwtService jwtService = new JwtService(properties, Clock.systemUTC());
		AuthenticatedActor actor = new AuthenticatedActor(
				UUID.randomUUID(),
				"admin@paylink.eg",
				Role.ADMIN.name()
		);
		String token = jwtService.generateToken(actor);
		String tampered = token.substring(0, token.length() - 4) + "abcd";

		assertThatThrownBy(() -> jwtService.parseAndValidate(tampered))
				.isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsWrongIssuer() {
		JwtService issuerA = new JwtService(new JwtProperties(TEST_SECRET, 60, "paylink"), Clock.systemUTC());
		JwtService issuerB = new JwtService(new JwtProperties(TEST_SECRET, 60, "other-app"), Clock.systemUTC());
		AuthenticatedActor actor = new AuthenticatedActor(
				UUID.randomUUID(),
				"support@paylink.eg",
				Role.SUPPORT.name()
		);

		String token = issuerA.generateToken(actor);

		assertThatThrownBy(() -> issuerB.parseAndValidate(token))
				.isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsShortSecretKey() {
		JwtProperties weakProps = new JwtProperties("too-short", 60, "paylink");
		assertThatThrownBy(() -> new JwtService(weakProps, Clock.systemUTC()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("256 bits");
	}
}
