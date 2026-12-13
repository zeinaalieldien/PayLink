package com.paylink.paylink.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized JWT configuration properties.
 */
@ConfigurationProperties(prefix = "paylink.security.jwt")
public record JwtProperties(
		String secret,
		long expirationMinutes,
		String issuer
) {
}
