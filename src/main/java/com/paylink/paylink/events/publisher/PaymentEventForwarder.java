package com.paylink.paylink.events.publisher;

import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.event.PaymentNotificationMappingSupport;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.event.PaymentStatusChangedEvent;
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
import java.time.Instant;
import java.util.UUID;

/**
 * Listens after commit to Person 2's {@link PaymentStatusChangedEvent} and forwards typed domain events
 * ({@link PaymentCompletedEvent}, {@link PaymentFailedEvent}, {@link NotificationRequestedEvent}, and
 * {@link PaymentStatusChangedEvent}) to RabbitMQ without blocking or rolling back payment processing.
 */
@Component
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentEventForwarder {

	private static final Logger log = LoggerFactory.getLogger(PaymentEventForwarder.class);

	private final PayLinkEventPublisher eventPublisher;
	private final PaymentRepository paymentRepository;
	private final BillerRepository billerRepository;
	private final String defaultCurrency;

	public PaymentEventForwarder(
			PayLinkEventPublisher eventPublisher,
			PaymentRepository paymentRepository,
			BillerRepository billerRepository,
			@Value("${paylink.app.currency:EGP}") String defaultCurrency
	) {
		this.eventPublisher = eventPublisher;
		this.paymentRepository = paymentRepository;
		this.billerRepository = billerRepository;
		this.defaultCurrency = defaultCurrency;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onPaymentStatusChanged(PaymentStatusChangedEvent event) {
		if (event == null || event.newStatus() == null) {
			return;
		}
		try {
			eventPublisher.publishPaymentStatusChanged(event);

			PaymentLifecycleStatus notificationStatus = mapNotificationStatus(
					event.oldStatus(), event.newStatus(), event.reason()
			);
			if (notificationStatus == null) {
				return;
			}

			Payment payment = event.paymentId() != null
					? paymentRepository.findById(event.paymentId()).orElse(null)
					: null;
			String billerName = PaymentNotificationMappingSupport.resolveBillerName(payment, billerRepository);
			BigDecimal amount = payment != null && payment.getAmount() != null
					? payment.getAmount()
					: defaultZero(event.totalAmount());
			BigDecimal feeAmount = payment != null && payment.getFeeAmount() != null
					? payment.getFeeAmount()
					: BigDecimal.ZERO;
			BigDecimal totalAmount = event.totalAmount() != null
					? event.totalAmount()
					: (payment != null && payment.getTotalAmount() != null ? payment.getTotalAmount() : BigDecimal.ZERO);
			Instant occurredAt = event.occurredAt() != null ? event.occurredAt() : Instant.now();
			String failureReason = PaymentNotificationMappingSupport.resolveFailureReason(
					notificationStatus, event.reason(), payment);

			if (notificationStatus == PaymentLifecycleStatus.COMPLETED) {
				eventPublisher.publishPaymentCompleted(new PaymentCompletedEvent(
						UUID.randomUUID().toString(),
						event.paymentId(),
						event.paymentReference(),
						event.customerId(),
						payment != null ? payment.getBillerId() : null,
						billerName,
						amount,
						feeAmount,
						totalAmount,
						defaultCurrency,
						event.billerReference() != null ? event.billerReference()
								: (payment != null ? payment.getBillerReference() : null),
						occurredAt
				));
			} else if (notificationStatus == PaymentLifecycleStatus.FAILED) {
				eventPublisher.publishPaymentFailed(new PaymentFailedEvent(
						UUID.randomUUID().toString(),
						event.paymentId(),
						event.paymentReference(),
						event.customerId(),
						payment != null ? payment.getBillerId() : null,
						billerName,
						amount,
						feeAmount,
						totalAmount,
						defaultCurrency,
						failureReason,
						event.newStatus() == PaymentStatus.REFUNDED,
						occurredAt
				));
			}

			eventPublisher.publishNotificationRequested(new NotificationRequestedEvent(
					UUID.randomUUID().toString(),
					event.paymentReference(),
					event.customerId(),
					billerName,
					totalAmount,
					defaultCurrency,
					notificationStatus,
					failureReason,
					occurredAt
			));
		} catch (RuntimeException ex) {
			log.error("Failed to publish payment domain event to RabbitMQ ref={} status={}",
					event.paymentReference(), event.newStatus(), ex);
		}
	}

	public static PaymentLifecycleStatus mapNotificationStatus(
			PaymentStatus oldStatus,
			PaymentStatus newStatus,
			String reason
	) {
		return PaymentNotificationMappingSupport.mapStatus(oldStatus, newStatus, reason);
	}

	private BigDecimal defaultZero(BigDecimal value) {
		return value != null ? value : BigDecimal.ZERO;
	}
}
