package com.paylink.paylink.security;

import com.paylink.paylink.common.exception.ApiErrorResponse;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Shared JSON error writer for Spring Security 401 and 403 handlers.
 */
@Component
public class SecurityJsonErrorWriter {

	private final ObjectMapper objectMapper;

	public SecurityJsonErrorWriter(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public void write(
			HttpServletRequest request,
			HttpServletResponse response,
			HttpStatus status,
			String code,
			String message
	) throws IOException {
		ApiErrorResponse payload = ApiErrorResponse.of(
				status.value(),
				status.getReasonPhrase(),
				code,
				message,
				request.getRequestURI(),
				CorrelationIdFilter.resolveOrGenerate(request)
		);
		response.setStatus(status.value());
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		objectMapper.writeValue(response.getWriter(), payload);
	}
}
