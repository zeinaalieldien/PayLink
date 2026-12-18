package com.paylink.paylink.notifications.event;

import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;

/**
 * Fallback direct bridge for Person 2's payment lifecycle events when RabbitMQ event routing is disabled.
 * When RabbitMQ is enabled, {@code PaymentEventForwarder} and {@code NotificationEventConsumer} handle delivery.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "false")
public class PaymentDomainNotificationBridge {

	private static final Logger log = LoggerFactory.getLogger(PaymentDomainNotificationBridge.class);

	private final PaymentNotificationPort paymentNotificationPort;
	private final PaymentRepository paymentRepository;
	private final BillerRepository billerRepository;
	private final String defaultCurrency;

	public PaymentDomainNotificationBridge(
			PaymentNotificationPort paymentNotificationPort,
			PaymentRepository paymentRepository,
			BillerRepository billerRepository,
			@Value("${paylink.app.currency:EGP}") String defaultCurrency
	) {
		this.paymentNotificationPort = paymentNotificationPort;
		this.paymentRepository = paymentRepository;
		this.billerRepository = billerRepository;
		this.defaultCurrency = defaultCurrency;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onPaymentDomainStatusChanged(com.paylink.paylink.payment.event.PaymentStatusChangedEvent event) {
		if (event == null || event.newStatus() == null) {
			return;
		}
		PaymentLifecycleStatus targetStatus = mapStatus(event.oldStatus(), event.newStatus(), event.reason());
		if (targetStatus == null) {
			return;
		}

		try {
			Payment payment = event.paymentId() != null
					? paymentRepository.findById(event.paymentId()).orElse(null)
					: null;
			String billerName = PaymentNotificationMappingSupport.resolveBillerName(payment, billerRepository);
			BigDecimal amount = event.totalAmount() != null
					? event.totalAmount()
					: (payment != null ? payment.getTotalAmount() : BigDecimal.ZERO);
			String failureReason = PaymentNotificationMappingSupport.resolveFailureReason(
					targetStatus, event.reason(), payment);

			paymentNotificationPort.notifyPaymentStatus(new PaymentStatusChangedEvent(
					event.paymentReference(),
					event.customerId(),
					null,
					null,
					null,
					billerName,
					amount,
					defaultCurrency,
					targetStatus,
					failureReason,
					null,
					event.occurredAt()
			));
		} catch (RuntimeException ex) {
			log.error("Failed to bridge payment event ref={} status={} to notifications",
					event.paymentReference(), event.newStatus(), ex);
		}
	}

	static PaymentLifecycleStatus mapStatus(PaymentStatus oldStatus, PaymentStatus newStatus, String reason) {
		return PaymentNotificationMappingSupport.mapStatus(oldStatus, newStatus, reason);
	}
}
