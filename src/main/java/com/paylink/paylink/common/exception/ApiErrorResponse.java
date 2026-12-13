package com.paylink.paylink.common.exception;

import java.time.Instant;
import java.util.Map;

/**
 * Standard error payload returned by REST exception handlers and security filters.
 */
public record ApiErrorResponse(
		Instant timestamp,
		int status,
		String error,
		String code,
		String message,
		String path,
		String correlationId,
		Map<String, String> validationErrors
) {
	public static ApiErrorResponse of(
			int status,
			String error,
			String code,
			String message,
			String path,
			String correlationId
	) {
		return new ApiErrorResponse(Instant.now(), status, error, code, message, path, correlationId, null);
	}
}
