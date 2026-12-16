package com.paylink.paylink.security;

import com.paylink.paylink.common.security.AuthenticatedActor;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

/**
 * Generates and validates HMAC-SHA256 JWT tokens for PayLink RBAC authentication.
 */
@Service
public class JwtService {

	private static final int MIN_KEY_BYTES = 32;

	private final JwtProperties properties;
	private final SecretKey secretKey;
	private final Clock clock;

	@Autowired
	public JwtService(JwtProperties properties) {
		this(properties, Clock.systemUTC());
	}

	JwtService(JwtProperties properties, Clock clock) {
		this.properties = properties;
		this.clock = clock;
		this.secretKey = buildSigningKey(properties.secret());
	}

	public String generateToken(AuthenticatedActor actor) {
		Instant now = clock.instant();
		Instant expiry = now.plus(properties.expirationMinutes(), ChronoUnit.MINUTES);

		return Jwts.builder()
				.subject(actor.userId().toString())
				.issuer(properties.issuer())
				.issuedAt(Date.from(now))
				.expiration(Date.from(expiry))
				.claim("email", actor.email())
				.claim("role", actor.role())
				.signWith(secretKey)
				.compact();
	}

	public AuthenticatedActor parseAndValidate(String token) {
		Claims claims = Jwts.parser()
				.verifyWith(secretKey)
				.requireIssuer(properties.issuer())
				.clock(() -> Date.from(clock.instant()))
				.build()
				.parseSignedClaims(token)
				.getPayload();

		UUID userId = parseUserId(claims.getSubject());
		String email = claims.get("email", String.class);
		String role = claims.get("role", String.class);
		if (role == null || role.isBlank()) {
			throw new JwtException("Missing role claim in JWT");
		}
		return new AuthenticatedActor(userId, email, role);
	}

	private UUID parseUserId(String subject) {
		if (subject == null || subject.isBlank()) {
			throw new JwtException("Missing subject claim in JWT");
		}
		try {
			return UUID.fromString(subject);
		} catch (IllegalArgumentException ex) {
			throw new JwtException("Invalid subject UUID in JWT", ex);
		}
	}

	private SecretKey buildSigningKey(String configuredSecret) {
		if (configuredSecret == null || configuredSecret.isBlank()) {
			throw new IllegalStateException("paylink.security.jwt.secret must be configured");
		}
		byte[] keyBytes;
		try {
			byte[] decoded = Decoders.BASE64.decode(configuredSecret.trim());
			keyBytes = decoded.length >= MIN_KEY_BYTES
					? decoded
					: configuredSecret.getBytes(StandardCharsets.UTF_8);
		} catch (DecodingException | IllegalArgumentException ex) {
			keyBytes = configuredSecret.getBytes(StandardCharsets.UTF_8);
		}
		if (keyBytes.length < MIN_KEY_BYTES) {
			throw new IllegalStateException("JWT secret must be at least 256 bits (32 bytes)");
		}
		return Keys.hmacShaKeyFor(keyBytes);
	}
}
