package com.paylink.paylink.notifications.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationResponse;
import com.paylink.paylink.notifications.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Customer-facing endpoints for viewing personal payment notifications (FR-26).
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

	private final NotificationService notificationService;
	private final CurrentActorProvider currentActorProvider;

	public NotificationController(
			NotificationService notificationService,
			CurrentActorProvider currentActorProvider
	) {
		this.notificationService = notificationService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping("/me")
	@PreAuthorize("hasRole('CUSTOMER')")
	public ResponseEntity<List<NotificationResponse>> getMyNotifications() {
		UUID customerId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(notificationService.getCustomerNotifications(customerId));
	}
}
