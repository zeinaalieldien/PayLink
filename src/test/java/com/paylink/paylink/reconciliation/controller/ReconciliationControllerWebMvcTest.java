package com.paylink.paylink.reconciliation.controller;

import com.paylink.paylink.common.exception.GlobalExceptionHandler;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationSummaryResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.SettlementFileUploadResponse;
import com.paylink.paylink.reconciliation.entity.DiscrepancyResolutionStatus;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.entity.ReconciliationStatus;
import com.paylink.paylink.reconciliation.entity.SettlementFileStatus;
import com.paylink.paylink.reconciliation.service.ReconciliationService;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ReconciliationController.class)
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
class ReconciliationControllerWebMvcTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtService jwtService;

	@MockitoBean
	private ReconciliationService reconciliationService;

	@Test
	void enforcesRbacAndExposesUploadRunReportAndDiscrepancyEndpoints() throws Exception {
		UUID adminId = UUID.randomUUID();
		UUID supportId = UUID.randomUUID();
		UUID customerId = UUID.randomUUID();
		UUID fileId = UUID.randomUUID();
		UUID recId = UUID.randomUUID();
		UUID discId = UUID.randomUUID();
		UUID billerId = UUID.randomUUID();

		String adminToken = tokenFor(adminId, Role.ADMIN);
		String supportToken = tokenFor(supportId, Role.SUPPORT);
		String customerToken = tokenFor(customerId, Role.CUSTOMER);

		MockMultipartFile csvFile = new MockMultipartFile(
				"file",
				"electroco.csv",
				"text/csv",
				"biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date\n"
						.getBytes(StandardCharsets.UTF_8)
		);

		when(reconciliationService.uploadSettlementFile(eq("ELECTROCO"), any(), eq("electroco.csv"), any(), eq(adminId)))
				.thenReturn(new SettlementFileUploadResponse(
						fileId, billerId, "ELECTROCO", "electroco.csv", "a".repeat(64),
						LocalDate.of(2026, 12, 18), 0, 0, 0, 0, SettlementFileStatus.UPLOADED, false, Instant.now()
				));

		DiscrepancyResponse disc = new DiscrepancyResponse(
				discId, recId, DiscrepancyType.AMOUNT_MISMATCH, UUID.randomUUID(), "PAY-1", "ELC-1",
				new BigDecimal("100.00"), new BigDecimal("90.00"), "COMPLETED", "COMPLETED", "EGP",
				"Mismatch", DiscrepancyResolutionStatus.OPEN, null, null, null, Instant.now()
		);
		when(reconciliationService.runReconciliation(fileId, adminId)).thenReturn(new ReconciliationReportResponse(
				recId, fileId, billerId, "ELECTROCO", "electroco.csv", LocalDate.of(2026, 12, 18),
				Instant.now(), 1, 0, 0, 0, 1, 0, 0, 0,
				ReconciliationStatus.DISCREPANCIES_FOUND, false, List.of(disc)
		));
		when(reconciliationService.listReconciliationRuns(null)).thenReturn(List.of(
				new ReconciliationSummaryResponse(
						recId, fileId, billerId, "ELECTROCO", "electroco.csv", LocalDate.of(2026, 12, 18),
						Instant.now(), 1, 0, 0, 0, 1, 0, 0, 0,
						ReconciliationStatus.DISCREPANCIES_FOUND
				)
		));
		when(reconciliationService.getDiscrepancy(discId)).thenReturn(disc);
		when(reconciliationService.reviewDiscrepancy(eq(discId), any(), eq(supportId))).thenReturn(
				new DiscrepancyResponse(
						discId, recId, DiscrepancyType.AMOUNT_MISMATCH, disc.paymentId(), "PAY-1", "ELC-1",
						disc.expectedAmount(), disc.settledAmount(), "COMPLETED", "COMPLETED", "EGP",
						"Mismatch", DiscrepancyResolutionStatus.RESOLVED, "Checked with biller",
						supportId, Instant.now(), disc.createdAt()
				)
		);

		// Customer is denied access
		mockMvc.perform(get("/api/reconciliations")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isForbidden());

		// Admin uploads and triggers reconciliation
		mockMvc.perform(multipart("/api/reconciliations/settlement-files")
						.file(csvFile)
						.param("billerCode", "ELECTROCO")
						.param("settlementDate", "2026-12-18")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.billerCode").value("ELECTROCO"));

		mockMvc.perform(post("/api/reconciliations/files/" + fileId + "/run")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.overallStatus").value("DISCREPANCIES_FOUND"));

		// Support can view history, single discrepancy, and review discrepancy, but cannot upload
		mockMvc.perform(get("/api/reconciliations")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].reconciliationId").value(recId.toString()));

		mockMvc.perform(get("/api/reconciliations/discrepancies/" + discId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.discrepancyType").value("AMOUNT_MISMATCH"));

		mockMvc.perform(post("/api/reconciliations/discrepancies/" + discId + "/review")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"resolutionStatus\":\"RESOLVED\",\"resolutionNotes\":\"Checked with biller\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.resolutionStatus").value("RESOLVED"));

		mockMvc.perform(multipart("/api/reconciliations/settlement-files")
						.file(csvFile)
						.param("billerCode", "ELECTROCO")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isForbidden());
	}

	private String tokenFor(UUID userId, Role role) {
		return jwtService.generateToken(new AuthenticatedActor(
				userId, role.name().toLowerCase() + "@paylink.eg", role.name()
		));
	}
}
