package com.paylink.paylink.payment;

import com.paylink.paylink.common.exception.GlobalExceptionHandler;
import com.paylink.paylink.common.exception.IdempotencyConflictException;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import com.paylink.paylink.payment.controller.PaymentController;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentResponse;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentStatusHistoryResponse;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.fraud.FraudCheckException;
import com.paylink.paylink.payment.service.PaymentProcessingService;
import com.paylink.paylink.security.JwtAuthenticationFilter;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.RestAccessDeniedHandler;
import com.paylink.paylink.security.RestAuthenticationEntryPoint;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.security.SecurityConfig;
import com.paylink.paylink.security.SecurityCurrentActorProvider;
import com.paylink.paylink.security.SecurityJsonErrorWriter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PaymentController.class)
@Import({
		SecurityConfig.class,
		JwtService.class,
		JwtAuthenticationFilter.class,
		RestAuthenticationEntryPoint.class,
		RestAccessDeniedHandler.class,
		SecurityJsonErrorWriter.class,
		SecurityCurrentActorProvider.class,
		CorrelationIdFilter.class,
		GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
		"paylink.security.jwt.secret=cGF5bGluay10ZXN0LWp3dC1zZWNyZXQta2V5LWF0LWxlYXN0LTI1Ni1iaXRzLWxvbmc=",
		"paylink.security.jwt.expiration-minutes=60",
		"paylink.security.jwt.issuer=paylink"
})
class PaymentControllerWebMvcTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtService jwtService;

	@MockitoBean
	private PaymentProcessingService paymentProcessingService;

	@Test
	void createsPaymentAndFetchesByIdReferenceAndHistory() throws Exception {
		UUID customerId = UUID.randomUUID();
		UUID paymentId = UUID.randomUUID();
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();
		String customerToken = token(customerId, Role.CUSTOMER);

		PaymentResponse response = new PaymentResponse(
				paymentId,
				"PAY-ABC123",
				customerId,
				UUID.randomUUID(),
				billerId,
				serviceId,
				new BigDecimal("100.00"),
				new BigDecimal("2.50"),
				new BigDecimal("102.50"),
				PaymentStatus.COMPLETED,
				"EXT-1",
				null,
				false,
				0,
				Instant.now(),
				Instant.now()
		);

		when(paymentProcessingService.processPayment(eq(customerId), any(), eq("pay-req-1"))).thenReturn(response);
		when(paymentProcessingService.getPaymentById(eq(paymentId), any())).thenReturn(response);
		when(paymentProcessingService.getPaymentByReference(eq("PAY-ABC123"), any())).thenReturn(response);
		when(paymentProcessingService.getPaymentHistory(eq(paymentId), any())).thenReturn(List.of(
				new PaymentStatusHistoryResponse(
						UUID.randomUUID(), paymentId, null, PaymentStatus.INITIATED, "Initiated", customerId, "corr", Instant.now()
				),
				new PaymentStatusHistoryResponse(
						UUID.randomUUID(), paymentId, PaymentStatus.SENT_TO_BILLER, PaymentStatus.COMPLETED, "Paid", customerId, "corr", Instant.now()
				)
		));

		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.header("Idempotency-Key", "pay-req-1")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "billerId": "%s",
								  "serviceId": "%s",
								  "amount": 100.00,
								  "inputs": { "meterNumber": "12345678" }
								}
								""".formatted(billerId, serviceId)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.paymentReference").value("PAY-ABC123"))
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.totalAmount").value(102.50));

		mockMvc.perform(get("/api/payments/{paymentId}", paymentId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.paymentId").value(paymentId.toString()));

		mockMvc.perform(get("/api/payments/reference/{ref}", "PAY-ABC123")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.paymentReference").value("PAY-ABC123"));

		mockMvc.perform(get("/api/payments/{paymentId}/history", paymentId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(2));
	}

	@Test
	void mapsInsufficientFundsFraudConflictAndRbacErrorsProperly() throws Exception {
		UUID customerId = UUID.randomUUID();
		String customerToken = token(customerId, Role.CUSTOMER);
		String agentToken = token(UUID.randomUUID(), Role.AGENT);
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();
		String body = """
				{
				  "billerId": "%s",
				  "serviceId": "%s",
				  "amount": 100.00
				}
				""".formatted(billerId, serviceId);

		// Non-customer denied -> 403
		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
						.header("Idempotency-Key", "k-agent")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isForbidden());

		when(paymentProcessingService.processPayment(eq(customerId), any(), eq("k-insuff")))
				.thenThrow(new InsufficientFundsException("Insufficient available balance"));
		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.header("Idempotency-Key", "k-insuff")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().is(422))
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

		when(paymentProcessingService.processPayment(eq(customerId), any(), eq("k-fraud")))
				.thenThrow(new FraudCheckException("Velocity limit exceeded"));
		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.header("Idempotency-Key", "k-fraud")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("FRAUD_CHECK_REJECTED"));

		when(paymentProcessingService.processPayment(eq(customerId), any(), eq("k-conflict")))
				.thenThrow(new IdempotencyConflictException("Payload mismatch"));
		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.header("Idempotency-Key", "k-conflict")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
	}

	private String token(UUID userId, Role role) {
		return jwtService.generateToken(new AuthenticatedActor(
				userId,
				role.name().toLowerCase() + "@paylink.eg",
				role.name()
		));
	}
}
