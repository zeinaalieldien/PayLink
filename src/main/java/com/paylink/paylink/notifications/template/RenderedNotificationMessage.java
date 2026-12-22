package com.paylink.paylink.notifications.template;

/**
 * Rendered notification subject/title and message body produced by a template.
 */
public record RenderedNotificationMessage(
		String templateCode,
		String subject,
		String body
) {
}
