package com.paylink.paylink.notifications.controller;

import com.paylink.paylink.common.exception.GlobalExceptionHandler;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.common.web.CorrelationIdFilter;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationAttemptResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.RetryBatchResponse;
import com.paylink.paylink.notifications.entity.NotificationAttemptOutcome;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.service.NotificationService;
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

@WebMvcTest(controllers = {NotificationController.class, AdminNotificationController.class})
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
class NotificationControllersWebMvcTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtService jwtService;

	@MockitoBean
	private NotificationService notificationService;

	@Test
	void customerCanReadOwnNotificationsAndIsDeniedAdminEndpoints() throws Exception {
		UUID customerId = UUID.randomUUID();
		String customerToken = tokenFor(customerId, "cust@paylink.eg", Role.CUSTOMER);
		NotificationResponse item = sampleResponse(customerId, "PAY-100");
		when(notificationService.getCustomerNotifications(customerId)).thenReturn(List.of(item));

		mockMvc.perform(get("/api/notifications/me")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].paymentReference").value("PAY-100"))
				.andExpect(jsonPath("$[0].channel").value("SMS"));

		mockMvc.perform(get("/api/admin/notifications/payment/PAY-100")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

		mockMvc.perform(get("/api/notifications/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void adminAndSupportPermissionsAndValidationAreEnforced() throws Exception {
		UUID adminId = UUID.randomUUID();
		UUID supportId = UUID.randomUUID();
		UUID customerId = UUID.randomUUID();
		UUID notifId = UUID.randomUUID();

		String adminToken = tokenFor(adminId, "admin@paylink.eg", Role.ADMIN);
		String supportToken = tokenFor(supportId, "support@paylink.eg", Role.SUPPORT);

		when(notificationService.notifyPaymentStatus(any())).thenReturn(new NotificationDispatchSummary(
				"PAY-200",
				NotificationType.PAYMENT_COMPLETED,
				3,
				0,
				List.of(sampleResponse(customerId, "PAY-200"))
		));
		when(notificationService.retryNotification(eq(notifId), eq(supportId)))
				.thenReturn(sampleResponse(customerId, "PAY-200"));
		when(notificationService.retryDueNotifications())
				.thenReturn(new RetryBatchResponse(1, 1, 0, 0));
		when(notificationService.getNotificationAttempts(notifId))
				.thenReturn(List.of(new NotificationAttemptResponse(
						UUID.randomUUID(), notifId, 1, false,
						NotificationAttemptOutcome.DELIVERED, "MOCK-SMS-12345678", null, Instant.now(), null
				)));

		mockMvc.perform(post("/api/admin/notifications/payment-events")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "paymentReference": "PAY-200",
								  "customerId": "%s",
								  "billerName": "ElectroCo",
								  "amount": 120.50,
								  "currency": "EGP",
								  "status": "COMPLETED"
								}
								""".formatted(customerId)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.paymentReference").value("PAY-200"))
				.andExpect(jsonPath("$.createdCount").value(3));

		// Validation failure returns 400 VALIDATION_ERROR
		mockMvc.perform(post("/api/admin/notifications/payment-events")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"paymentReference\":\"\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		// Support can retry individual notification, but cannot trigger payment events
		mockMvc.perform(post("/api/admin/notifications/" + notifId + "/retry")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DELIVERED"));

		mockMvc.perform(get("/api/admin/notifications/" + notifId + "/attempts")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].attemptNumber").value(1))
				.andExpect(jsonPath("$[0].outcome").value("DELIVERED"));

		mockMvc.perform(post("/api/admin/notifications/payment-events")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + supportToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "paymentReference": "PAY-200",
								  "customerId": "%s",
								  "billerName": "ElectroCo",
								  "amount": 120.50,
								  "status": "COMPLETED"
								}
								""".formatted(customerId)))
				.andExpect(status().isForbidden());

		mockMvc.perform(post("/api/admin/notifications/retry-due")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.deliveredCount").value(1));
	}

	private String tokenFor(UUID userId, String email, Role role) {
		return jwtService.generateToken(new AuthenticatedActor(userId, email, role.name()));
	}

	private static NotificationResponse sampleResponse(UUID customerId, String reference) {
		Instant now = Instant.parse("2026-12-18T12:00:00Z");
		return new NotificationResponse(
				UUID.randomUUID(),
				reference,
				customerId,
				NotificationChannel.SMS,
				NotificationType.PAYMENT_COMPLETED,
				"PAYMENT_COMPLETED_V1",
				"01012345678",
				"PayLink Payment Confirmed - " + reference,
				"Your payment is completed.",
				NotificationStatus.DELIVERED,
				1,
				0,
				3,
				4,
				"MOCK-SMS-12345678",
				null,
				null,
				now,
				now,
				now
		);
	}
}
