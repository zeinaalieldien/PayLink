package com.paylink.paylink.events.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for PayLink's RabbitMQ event bus, routing keys, and consumer retry behavior.
 */
@ConfigurationProperties(prefix = "paylink.events")
public class EventMessagingProperties {

	private RabbitMq rabbitmq = new RabbitMq();
	private Consumer consumer = new Consumer();
	private ReconciliationEvents reconciliation = new ReconciliationEvents();

	public RabbitMq getRabbitmq() {
		return rabbitmq;
	}

	public void setRabbitmq(RabbitMq rabbitmq) {
		this.rabbitmq = rabbitmq != null ? rabbitmq : new RabbitMq();
	}

	public Consumer getConsumer() {
		return consumer;
	}

	public void setConsumer(Consumer consumer) {
		this.consumer = consumer != null ? consumer : new Consumer();
	}

	public ReconciliationEvents getReconciliation() {
		return reconciliation;
	}

	public void setReconciliation(ReconciliationEvents reconciliation) {
		this.reconciliation = reconciliation != null ? reconciliation : new ReconciliationEvents();
	}

	public static class RabbitMq {
		private boolean enabled = true;
		private String exchange = "paylink.events";
		private String deadLetterExchange = "paylink.events.dlx";
		private String notificationsQueue = "paylink.notifications.queue";
		private String notificationsDlq = "paylink.notifications.dlq";
		private String reconciliationQueue = "paylink.reconciliation.queue";
		private String reconciliationDlq = "paylink.reconciliation.dlq";

		public boolean isEnabled() {
			return enabled;
		}

		public void setEnabled(boolean enabled) {
			this.enabled = enabled;
		}

		public String getExchange() {
			return exchange;
		}

		public void setExchange(String exchange) {
			this.exchange = exchange;
		}

		public String getDeadLetterExchange() {
			return deadLetterExchange;
		}

		public void setDeadLetterExchange(String deadLetterExchange) {
			this.deadLetterExchange = deadLetterExchange;
		}

		public String getNotificationsQueue() {
			return notificationsQueue;
		}

		public void setNotificationsQueue(String notificationsQueue) {
			this.notificationsQueue = notificationsQueue;
		}

		public String getNotificationsDlq() {
			return notificationsDlq;
		}

		public void setNotificationsDlq(String notificationsDlq) {
			this.notificationsDlq = notificationsDlq;
		}

		public String getReconciliationQueue() {
			return reconciliationQueue;
		}

		public void setReconciliationQueue(String reconciliationQueue) {
			this.reconciliationQueue = reconciliationQueue;
		}

		public String getReconciliationDlq() {
			return reconciliationDlq;
		}

		public void setReconciliationDlq(String reconciliationDlq) {
			this.reconciliationDlq = reconciliationDlq;
		}
	}

	public static class Consumer {
		private int maxAttempts = 3;
		private long retryDelayMs = 250;

		public int getMaxAttempts() {
			return maxAttempts;
		}

		public void setMaxAttempts(int maxAttempts) {
			this.maxAttempts = Math.max(1, maxAttempts);
		}

		public long getRetryDelayMs() {
			return retryDelayMs;
		}

		public void setRetryDelayMs(long retryDelayMs) {
			this.retryDelayMs = Math.max(0, retryDelayMs);
		}
	}

	public static class ReconciliationEvents {
		private boolean autoRunOnSettlement = false;

		public boolean isAutoRunOnSettlement() {
			return autoRunOnSettlement;
		}

		public void setAutoRunOnSettlement(boolean autoRunOnSettlement) {
			this.autoRunOnSettlement = autoRunOnSettlement;
		}
	}
}
