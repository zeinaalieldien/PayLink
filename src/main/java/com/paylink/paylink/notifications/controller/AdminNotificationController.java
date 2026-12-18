package com.paylink.paylink.notifications.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationAttemptResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.RetryBatchResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.SendPaymentNotificationRequest;
import com.paylink.paylink.notifications.event.PaymentStatusChangedEvent;
import com.paylink.paylink.notifications.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Administrative and support endpoints for inspecting, testing, and retrying notifications.
 */
@RestController
@RequestMapping("/api/admin/notifications")
public class AdminNotificationController {

	private final NotificationService notificationService;
	private final CurrentActorProvider currentActorProvider;

	public AdminNotificationController(
			NotificationService notificationService,
			CurrentActorProvider currentActorProvider
	) {
		this.notificationService = notificationService;
		this.currentActorProvider = currentActorProvider;
	}

	@PostMapping("/payment-events")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<NotificationDispatchSummary> triggerPaymentNotification(
			@Valid @RequestBody SendPaymentNotificationRequest request
	) {
		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				request.paymentReference(),
				request.customerId(),
				null,
				null,
				null,
				request.billerName(),
				request.amount(),
				request.currency(),
				request.status(),
				request.failureReason(),
				request.channels(),
				Instant.now()
		);
		return ResponseEntity.status(HttpStatus.CREATED).body(notificationService.notifyPaymentStatus(event));
	}

	@GetMapping("/payment/{paymentReference}")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<List<NotificationResponse>> getByPaymentReference(@PathVariable String paymentReference) {
		return ResponseEntity.ok(notificationService.getNotificationsByPaymentReference(paymentReference));
	}

	@GetMapping("/customer/{customerId}")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<List<NotificationResponse>> getByCustomerId(@PathVariable UUID customerId) {
		return ResponseEntity.ok(notificationService.getCustomerNotifications(customerId));
	}

	@GetMapping("/{notificationId}/attempts")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT', 'REGULATOR')")
	public ResponseEntity<List<NotificationAttemptResponse>> getAttempts(@PathVariable UUID notificationId) {
		return ResponseEntity.ok(notificationService.getNotificationAttempts(notificationId));
	}

	@PostMapping("/{notificationId}/retry")
	@PreAuthorize("hasAnyRole('ADMIN', 'SUPPORT')")
	public ResponseEntity<NotificationResponse> retryNotification(@PathVariable UUID notificationId) {
		UUID actorId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(notificationService.retryNotification(notificationId, actorId));
	}

	@PostMapping("/retry-due")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<RetryBatchResponse> retryDueNotifications() {
		return ResponseEntity.ok(notificationService.retryDueNotifications());
	}
}
