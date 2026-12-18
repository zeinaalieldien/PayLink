package com.paylink.paylink.notifications.service;

import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationAttemptResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.RetryBatchResponse;
import com.paylink.paylink.notifications.event.PaymentNotificationPort;

import java.util.List;
import java.util.UUID;

/**
 * Core service contract for dispatching, querying, and retrying customer notifications.
 */
public interface NotificationService extends PaymentNotificationPort {

	List<NotificationResponse> getCustomerNotifications(UUID customerId);

	List<NotificationResponse> getNotificationsByPaymentReference(String paymentReference);

	List<NotificationAttemptResponse> getNotificationAttempts(UUID notificationId);

	NotificationResponse retryNotification(UUID notificationId, UUID actorUserId);

	RetryBatchResponse retryDueNotifications();
}
