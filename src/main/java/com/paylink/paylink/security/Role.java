package com.paylink.paylink.security;

/**
 * System-wide user roles defined in the PayLink requirements and ERD.
 */
public enum Role {
	CUSTOMER,
	AGENT,
	SUPPORT,
	ADMIN,
	REGULATOR;

	public String authorityName() {
		return "ROLE_" + name();
	}
}
