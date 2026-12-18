package com.paylink.paylink.notifications.event;

import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;

/**
 * Public port allowing Payment Processing or other modules to trigger payment notifications
 * either directly or via Spring application events.
 */
public interface PaymentNotificationPort {

	NotificationDispatchSummary notifyPaymentStatus(PaymentStatusChangedEvent event);
}
