package com.paylink.paylink.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Returns a consistent 403 JSON payload when an authenticated actor lacks required RBAC permissions.
 */
@Component
public class RestAccessDeniedHandler implements AccessDeniedHandler {

	private final SecurityJsonErrorWriter errorWriter;

	public RestAccessDeniedHandler(SecurityJsonErrorWriter errorWriter) {
		this.errorWriter = errorWriter;
	}

	@Override
	public void handle(
			HttpServletRequest request,
			HttpServletResponse response,
			AccessDeniedException accessDeniedException
	) throws IOException {
		errorWriter.write(
				request,
				response,
				HttpStatus.FORBIDDEN,
				"ACCESS_DENIED",
				"You do not have permission to perform this action"
		);
	}
}
