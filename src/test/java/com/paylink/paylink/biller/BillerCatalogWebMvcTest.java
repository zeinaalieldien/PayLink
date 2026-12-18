package com.paylink.paylink.biller;

import com.paylink.paylink.biller.controller.AdminBillerController;
import com.paylink.paylink.biller.controller.BillerCatalogController;
import com.paylink.paylink.biller.dto.BillerDtos.BillerResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceFieldResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceResponse;
import com.paylink.paylink.biller.exception.BillerOrServiceDisabledException;
import com.paylink.paylink.biller.exception.DuplicateBillerCodeException;
import com.paylink.paylink.biller.service.BillerCatalogService;
import com.paylink.paylink.common.exception.GlobalExceptionHandler;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import com.paylink.paylink.pricing.entity.ServiceCategory;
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

@WebMvcTest(controllers = {BillerCatalogController.class, AdminBillerController.class})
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
class BillerCatalogWebMvcTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtService jwtService;

	@MockitoBean
	private BillerCatalogService billerCatalogService;

	@Test
	void unauthenticatedRequestIsRejectedWith401() throws Exception {
		mockMvc.perform(get("/api/billers"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void customerCanBrowseCatalogAndFieldsButCannotAccessAdminEndpoints() throws Exception {
		String customerToken = token(Role.CUSTOMER);
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();

		BillerServiceFieldResponse field = new BillerServiceFieldResponse(
				UUID.randomUUID(), "meterNumber", "Meter Number", "TEXT", true, "^[0-9]{8,14}$", 1
		);
		BillerServiceResponse svc = new BillerServiceResponse(
				serviceId, billerId, "ELECTRICITY_BILL", "Electricity Bill", null,
				ServiceCategory.ELECTRICITY, new BigDecimal("10.00"), new BigDecimal("10000.00"), true, List.of(field)
		);
		BillerResponse biller = new BillerResponse(
				billerId, "ELECTROCO", "ElectroCo", "Electricity", true, Instant.now(), Instant.now(), List.of(svc)
		);

		when(billerCatalogService.listActiveBillers()).thenReturn(List.of(biller));
		when(billerCatalogService.getServiceFields(billerId, serviceId, true)).thenReturn(List.of(field));

		mockMvc.perform(get("/api/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].code").value("ELECTROCO"));

		mockMvc.perform(get("/api/billers/{billerId}/services/{serviceId}/fields", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].fieldKey").value("meterNumber"));

		mockMvc.perform(get("/api/admin/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
	}

	@Test
	void adminValidationAndConflictResponsesAreReturnedCleanly() throws Exception {
		String adminToken = token(Role.ADMIN);

		// Invalid input -> 400 VALIDATION_ERROR
		mockMvc.perform(post("/api/admin/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "code": "",
								  "name": ""
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.validationErrors.code").exists())
				.andExpect(jsonPath("$.validationErrors.name").exists());

		// Duplicate biller code -> 409 DUPLICATE_BILLER_CODE
		when(billerCatalogService.createBiller(any(), any()))
				.thenThrow(new DuplicateBillerCodeException("Biller code already exists: ELECTROCO"));

		mockMvc.perform(post("/api/admin/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "code": "ELECTROCO",
								  "name": "ElectroCo"
								}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DUPLICATE_BILLER_CODE"));
	}

	@Test
	void validatePaymentEndpointRejectsDisabledService() throws Exception {
		String customerToken = token(Role.CUSTOMER);
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();

		when(billerCatalogService.validateServiceForPayment(eq(billerId), eq(serviceId), any(), any()))
				.thenThrow(new BillerOrServiceDisabledException("Service 'WATER_BILL' is currently disabled"));

		mockMvc.perform(post("/api/billers/{billerId}/services/{serviceId}/validate", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "amount": 100.00,
								  "inputs": { "subscriberNumber": "123456" }
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("BILLER_OR_SERVICE_DISABLED"));
	}

	private String token(Role role) {
		return jwtService.generateToken(new AuthenticatedActor(
				UUID.randomUUID(),
				role.name().toLowerCase() + "@paylink.eg",
				role.name()
		));
	}
}
