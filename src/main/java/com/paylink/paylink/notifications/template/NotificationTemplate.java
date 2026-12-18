package com.paylink.paylink.notifications.template;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;

/**
 * Strategy interface for rendering reusable notification messages per payment outcome.
 */
public interface NotificationTemplate {

	NotificationType supports();

	String templateCode();

	RenderedNotificationMessage render(NotificationTemplateData data, NotificationChannel channel);
}
