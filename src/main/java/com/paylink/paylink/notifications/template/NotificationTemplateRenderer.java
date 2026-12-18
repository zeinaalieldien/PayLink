package com.paylink.paylink.notifications.template;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Selects the registered NotificationTemplate by NotificationType and renders channel-ready messages.
 */
@Service
public class NotificationTemplateRenderer {

	private final Map<NotificationType, NotificationTemplate> templatesByType;

	public NotificationTemplateRenderer(List<NotificationTemplate> templates) {
		EnumMap<NotificationType, NotificationTemplate> map = new EnumMap<>(NotificationType.class);
		for (NotificationTemplate template : templates) {
			NotificationTemplate existing = map.put(template.supports(), template);
			if (existing != null) {
				throw new IllegalStateException("Duplicate notification template for type: " + template.supports());
			}
		}
		this.templatesByType = Map.copyOf(map);
	}

	public RenderedNotificationMessage render(
			NotificationType type,
			NotificationChannel channel,
			NotificationTemplateData data
	) {
		NotificationTemplate template = templatesByType.get(type);
		if (template == null) {
			throw new InvalidOperationException("No notification template configured for type: " + type);
		}
		return template.render(data, channel);
	}
}
