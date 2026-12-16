package com.paylink.paylink.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Returns a consistent 401 JSON payload when authentication is missing or invalid.
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final SecurityJsonErrorWriter errorWriter;

	public RestAuthenticationEntryPoint(SecurityJsonErrorWriter errorWriter) {
		this.errorWriter = errorWriter;
	}

	@Override
	public void commence(
			HttpServletRequest request,
			HttpServletResponse response,
			AuthenticationException authException
	) throws IOException {
		errorWriter.write(
				request,
				response,
				HttpStatus.UNAUTHORIZED,
				"UNAUTHORIZED",
				"Authentication is required or token is invalid"
		);
	}
}
