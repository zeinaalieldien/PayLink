package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Registry/Factory resolving the NotificationChannelAdapter for a given NotificationChannel.
 */
@Component
public class NotificationChannelAdapterFactory {

	private final Map<NotificationChannel, NotificationChannelAdapter> adaptersByChannel;

	public NotificationChannelAdapterFactory(List<NotificationChannelAdapter> adapters) {
		EnumMap<NotificationChannel, NotificationChannelAdapter> map = new EnumMap<>(NotificationChannel.class);
		for (NotificationChannelAdapter adapter : adapters) {
			NotificationChannelAdapter existing = map.put(adapter.channel(), adapter);
			if (existing != null) {
				throw new IllegalStateException("Duplicate notification adapter for channel: " + adapter.channel());
			}
		}
		this.adaptersByChannel = Map.copyOf(map);
	}

	public NotificationChannelAdapter forChannel(NotificationChannel channel) {
		NotificationChannelAdapter adapter = channel == null ? null : adaptersByChannel.get(channel);
		if (adapter == null) {
			throw new InvalidOperationException("Unsupported notification channel: " + channel);
		}
		return adapter;
	}
}
