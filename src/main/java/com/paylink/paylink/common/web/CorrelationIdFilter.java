package com.paylink.paylink.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Assigns or propagates X-Correlation-ID across requests for NFR-5 audit traceability.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

	public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
	public static final String CORRELATION_ID_MDC_KEY = "correlationId";
	public static final String CORRELATION_ID_ATTR = CorrelationIdFilter.class.getName() + ".CORRELATION_ID";

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain
	) throws ServletException, IOException {
		String correlationId = resolveCorrelationId(request.getHeader(CORRELATION_ID_HEADER));
		MDC.put(CORRELATION_ID_MDC_KEY, correlationId);
		request.setAttribute(CORRELATION_ID_ATTR, correlationId);
		response.setHeader(CORRELATION_ID_HEADER, correlationId);
		try {
			filterChain.doFilter(request, response);
		} finally {
			MDC.remove(CORRELATION_ID_MDC_KEY);
		}
	}

	public static String resolveOrGenerate(HttpServletRequest request) {
		if (request != null) {
			Object attr = request.getAttribute(CORRELATION_ID_ATTR);
			if (attr instanceof String value && !value.isBlank()) {
				return value;
			}
		}
		String mdcValue = MDC.get(CORRELATION_ID_MDC_KEY);
		return (mdcValue != null && !mdcValue.isBlank()) ? mdcValue : UUID.randomUUID().toString();
	}

	private String resolveCorrelationId(String headerValue) {
		if (headerValue == null || headerValue.isBlank()) {
			return UUID.randomUUID().toString();
		}
		String trimmed = headerValue.trim();
		return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
	}
}
