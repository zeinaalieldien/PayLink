package com.paylink.paylink.security;

import com.paylink.paylink.common.exception.GlobalExceptionHandler;
import com.paylink.paylink.common.exception.IdempotencyConflictException;
import com.paylink.paylink.common.exception.InsufficientFundsException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.LimitExceededException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SecurityRbacWebMvcTest.TestEndpointsController.class)
@Import({
		SecurityConfig.class,
		JwtService.class,
		JwtAuthenticationFilter.class,
		RestAuthenticationEntryPoint.class,
		RestAccessDeniedHandler.class,
		SecurityJsonErrorWriter.class,
		SecurityCurrentActorProvider.class,
		CorrelationIdFilter.class,
		GlobalExceptionHandler.class,
		SecurityRbacWebMvcTest.TestConfig.class
})
@TestPropertySource(properties = {
		"paylink.security.jwt.secret=cGF5bGluay10ZXN0LWp3dC1zZWNyZXQta2V5LWF0LWxlYXN0LTI1Ni1iaXRzLWxvbmc=",
		"paylink.security.jwt.expiration-minutes=60",
		"paylink.security.jwt.issuer=paylink"
})
class SecurityRbacWebMvcTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtService jwtService;

	@Test
	void authEndpointIsPublic() throws Exception {
		mockMvc.perform(get("/api/auth/ping"))
				.andExpect(status().isOk())
				.andExpect(header().exists(CorrelationIdFilter.CORRELATION_ID_HEADER));
	}

	@Test
	void unauthenticatedRequestReturns401JsonWithCorrelationId() throws Exception {
		mockMvc.perform(get("/api/test/customer").header(CorrelationIdFilter.CORRELATION_ID_HEADER, "corr-401"))
				.andExpect(status().isUnauthorized())
				.andExpect(header().string(CorrelationIdFilter.CORRELATION_ID_HEADER, "corr-401"))
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.correlationId").value("corr-401"));
	}

	@Test
	void invalidBearerTokenReturns401Json() throws Exception {
		mockMvc.perform(get("/api/test/customer")
						.header(HttpHeaders.AUTHORIZATION, "Bearer invalid.jwt.token"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void emptyBearerTokenReturns401Json() throws Exception {
		mockMvc.perform(get("/api/test/customer")
						.header(HttpHeaders.AUTHORIZATION, "Bearer "))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void customerJwtAccessesCustomerEndpointAndDeniedAdminEndpoint() throws Exception {
		UUID customerId = UUID.randomUUID();
		String token = jwtService.generateToken(new AuthenticatedActor(
				customerId,
				"cust@paylink.eg",
				Role.CUSTOMER.name()
		));

		mockMvc.perform(get("/api/test/customer")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.actorId").value(customerId.toString()));

		mockMvc.perform(get("/api/test/admin")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		mockMvc.perform(get("/api/test/support-refund")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
	}

	@Test
	void adminAndSupportRolesAreEnforced() throws Exception {
		String adminToken = jwtService.generateToken(new AuthenticatedActor(
				UUID.randomUUID(),
				"admin@paylink.eg",
				Role.ADMIN.name()
		));
		String supportToken = jwtService.generateToken(new AuthenticatedActor(
				UUID.randomUUID(),
				"support@paylink.eg",
				Role.SUPPORT.name()
		));

		mockMvc.perform(get("/api/test/admin")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/test/support-refund")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/test/admin")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isForbidden());
	}

	@Test
	void validationAndDomainExceptionsReturnStructuredErrors() throws Exception {
		String token = jwtService.generateToken(new AuthenticatedActor(
				UUID.randomUUID(),
				"cust@paylink.eg",
				Role.CUSTOMER.name()
		));

		mockMvc.perform(post("/api/test/validate")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.validationErrors.name").exists());

		mockMvc.perform(get("/api/test/insufficient")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().is(422))
				.andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

		mockMvc.perform(get("/api/test/limit")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().is(422))
				.andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));

		mockMvc.perform(get("/api/test/conflict")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

		mockMvc.perform(get("/api/test/not-found")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

		mockMvc.perform(get("/api/test/invalid-op")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OPERATION"));
	}

	@TestConfiguration
	static class TestConfig {
		@Bean
		TestEndpointsController testEndpointsController(CurrentActorProvider actorProvider) {
			return new TestEndpointsController(actorProvider);
		}
	}

	record SamplePayload(@NotBlank(message = "name is required") String name) {
	}

	record ActorResponse(String actorId) {
	}

	@RestController
	static class TestEndpointsController {

		private final CurrentActorProvider actorProvider;

		TestEndpointsController(CurrentActorProvider actorProvider) {
			this.actorProvider = actorProvider;
		}

		@GetMapping("/api/auth/ping")
		String ping() {
			return "ok";
		}

		@GetMapping("/api/test/customer")
		@PreAuthorize("hasRole('CUSTOMER')")
		ActorResponse customerOnly() {
			return new ActorResponse(actorProvider.requireCurrentActor().userId().toString());
		}

		@GetMapping("/api/test/admin")
		@PreAuthorize("hasRole('ADMIN')")
		String adminOnly() {
			return "admin-ok";
		}

		@GetMapping("/api/test/support-refund")
		@PreAuthorize("hasRole('SUPPORT')")
		String supportRefund() {
			return "refund-ok";
		}

		@PostMapping("/api/test/validate")
		String validate(@Valid @RequestBody SamplePayload payload) {
			return payload.name();
		}

		@GetMapping("/api/test/insufficient")
		String insufficient() {
			throw new InsufficientFundsException("Not enough balance");
		}

		@GetMapping("/api/test/limit")
		String limit() {
			throw new LimitExceededException("Daily limit exceeded");
		}

		@GetMapping("/api/test/conflict")
		String conflict() {
			throw new IdempotencyConflictException("Key mismatch");
		}

		@GetMapping("/api/test/not-found")
		String notFound() {
			throw new ResourceNotFoundException("Wallet missing");
		}

		@GetMapping("/api/test/invalid-op")
		String invalidOp() {
			throw new InvalidOperationException("Cannot refund UNKNOWN payment");
		}
	}
}
