package com.paylink.paylink.events.config;

/**
 * Canonical RabbitMQ exchange, queue, and routing key names for PayLink domain events.
 */
public final class EventTopologyConstants {

	private EventTopologyConstants() {
	}

	public static final String EVENTS_EXCHANGE = "paylink.events";
	public static final String DEAD_LETTER_EXCHANGE = "paylink.events.dlx";

	public static final String NOTIFICATIONS_QUEUE = "paylink.notifications.queue";
	public static final String NOTIFICATIONS_DLQ = "paylink.notifications.dlq";
	public static final String NOTIFICATIONS_DLQ_ROUTING_KEY = "notifications.dlq";

	public static final String RECONCILIATION_QUEUE = "paylink.reconciliation.queue";
	public static final String RECONCILIATION_DLQ = "paylink.reconciliation.dlq";
	public static final String RECONCILIATION_DLQ_ROUTING_KEY = "reconciliation.dlq";

	public static final String ROUTING_PAYMENT_COMPLETED = "payment.completed";
	public static final String ROUTING_PAYMENT_FAILED = "payment.failed";
	public static final String ROUTING_PAYMENT_STATUS_CHANGED = "payment.status.changed";
	public static final String ROUTING_NOTIFICATION_REQUESTED = "notification.requested";
	public static final String ROUTING_SETTLEMENT_RECEIVED = "settlement.received";
}
