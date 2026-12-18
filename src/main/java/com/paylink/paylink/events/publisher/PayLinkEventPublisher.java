package com.paylink.paylink.events.publisher;

import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.model.SettlementReceivedEvent;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;

/**
 * Port for publishing PayLink domain and integration events to the configured message broker.
 */
public interface PayLinkEventPublisher {

	void publishPaymentCompleted(PaymentCompletedEvent event);

	void publishPaymentFailed(PaymentFailedEvent event);

	void publishPaymentStatusChanged(PaymentStatusChangedEvent event);

	void publishNotificationRequested(NotificationRequestedEvent event);

	void publishSettlementReceived(SettlementReceivedEvent event);
}
