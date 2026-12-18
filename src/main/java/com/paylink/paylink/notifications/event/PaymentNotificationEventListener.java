package com.paylink.paylink.notifications.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listens for committed payment lifecycle events and dispatches customer notifications (FR-26).
 */
@Component
public class PaymentNotificationEventListener {

	private static final Logger log = LoggerFactory.getLogger(PaymentNotificationEventListener.class);

	private final PaymentNotificationPort paymentNotificationPort;

	public PaymentNotificationEventListener(PaymentNotificationPort paymentNotificationPort) {
		this.paymentNotificationPort = paymentNotificationPort;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onPaymentStatusChanged(PaymentStatusChangedEvent event) {
		if (event == null) {
			return;
		}
		try {
			paymentNotificationPort.notifyPaymentStatus(event);
		} catch (RuntimeException ex) {
			log.error("Failed to process payment notification event for reference={}", event.paymentReference(), ex);
		}
	}
}
