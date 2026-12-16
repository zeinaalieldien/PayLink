package com.paylink.paylink.common.security;

import java.util.UUID;

/**
 * Immutable snapshot of the authenticated actor for business services and audit logging.
 */
public record AuthenticatedActor(
		UUID userId,
		String email,
		String role
) {
	public boolean hasRole(String expectedRole) {
		return role != null && role.equalsIgnoreCase(expectedRole);
	}
}
