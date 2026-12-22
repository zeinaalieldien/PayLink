package com.paylink.paylink.events;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.audit.AuditLogRepository;
import com.paylink.paylink.events.config.EventTopologyConstants;
import com.paylink.paylink.events.idempotency.ProcessedBrokerEventRepository;
import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.model.PaymentFailedEvent;
import com.paylink.paylink.events.publisher.PayLinkEventPublisher;
import com.paylink.paylink.notifications.entity.Notification;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.repository.NotificationAttemptRepository;
import com.paylink.paylink.notifications.repository.NotificationRepository;
import com.paylink.paylink.reconciliation.service.ReconciliationService;
import com.paylink.paylink.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end RabbitMQ + MySQL integration tests verifying durable broker topology,
 * event publishing and consumption, duplicate delivery protection, and dead-letter routing.
 */
@SpringBootTest
class EventDrivenRabbitMqIntegrationTest {

	@Autowired
	private PayLinkEventPublisher eventPublisher;

	@Autowired
	@Qualifier("paylinkRabbitTemplate")
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private AmqpAdmin amqpAdmin;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private NotificationRepository notificationRepository;

	@Autowired
	private NotificationAttemptRepository attemptRepository;

	@Autowired
	private ProcessedBrokerEventRepository processedBrokerEventRepository;

	@Autowired
	private ReconciliationService reconciliationService;

	@Autowired
	private AuditLogRepository auditLogRepository;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Test
	void declaresDurableQueuesAndDeadLetterQueues() {
		Properties notifQueueProps = amqpAdmin.getQueueProperties(EventTopologyConstants.NOTIFICATIONS_QUEUE);
		Properties notifDlqProps = amqpAdmin.getQueueProperties(EventTopologyConstants.NOTIFICATIONS_DLQ);
		Properties reconQueueProps = amqpAdmin.getQueueProperties(EventTopologyConstants.RECONCILIATION_QUEUE);
		Properties reconDlqProps = amqpAdmin.getQueueProperties(EventTopologyConstants.RECONCILIATION_DLQ);

		assertThat(notifQueueProps).isNotNull();
		assertThat(notifDlqProps).isNotNull();
		assertThat(reconQueueProps).isNotNull();
		assertThat(reconDlqProps).isNotNull();
	}

	@Test
	void paymentCompletedAndFailedEventsFlowThroughRabbitMqAndDeduplicateReplays() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndSaveCustomer(suffix);
		String completedRef = "PAY-RMQ-OK-" + suffix;
		String failedRef = "PAY-RMQ-FAIL-" + suffix;
		String duplicateEventId = "evt-dup-" + suffix;

		try {
			eventPublisher.publishPaymentCompleted(new PaymentCompletedEvent(
					duplicateEventId,
					UUID.randomUUID(),
					completedRef,
					customer.getUserId(),
					UUID.randomUUID(),
					"ElectroCo",
					new BigDecimal("120.00"),
					new BigDecimal("3.00"),
					new BigDecimal("123.00"),
					"EGP",
					"BLR-OK-" + suffix,
					Instant.now()
			));

			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				List<Notification> created = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(completedRef);
				assertThat(created).hasSize(3);
				assertThat(created).allSatisfy(n -> {
					assertThat(n.getNotificationType()).isEqualTo(NotificationType.PAYMENT_COMPLETED);
					assertThat(n.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
				});
				assertThat(processedBrokerEventRepository.existsByConsumerNameAndEventId(
						"notifications-consumer", duplicateEventId)).isTrue();
				assertThat(processedBrokerEventRepository.existsByConsumerNameAndEventId(
						"reconciliation-consumer", duplicateEventId)).isTrue();
			});

			// Redeliver exact duplicate event ID: broker consumer skips without creating duplicate notifications
			eventPublisher.publishNotificationRequested(new NotificationRequestedEvent(
					duplicateEventId,
					completedRef,
					customer.getUserId(),
					"ElectroCo",
					new BigDecimal("123.00"),
					"EGP",
					PaymentLifecycleStatus.COMPLETED,
					null,
					Instant.now()
			));

			// Also send PaymentFailedEvent
			eventPublisher.publishPaymentFailed(new PaymentFailedEvent(
					"evt-fail-" + suffix,
					UUID.randomUUID(),
					failedRef,
					customer.getUserId(),
					UUID.randomUUID(),
					"AquaCo",
					new BigDecimal("45.00"),
					BigDecimal.ZERO,
					new BigDecimal("45.00"),
					"EGP",
					"Water meter unreachable",
					false,
					Instant.now()
			));

			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				List<Notification> failedNotifs = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(failedRef);
				assertThat(failedNotifs).hasSize(3);
				assertThat(failedNotifs).allSatisfy(n -> {
					assertThat(n.getNotificationType()).isEqualTo(NotificationType.PAYMENT_FAILED);
					assertThat(n.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
				});
				assertThat(notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(completedRef)).hasSize(3);
			});
		} finally {
			cleanupNotificationsForRef(completedRef);
			cleanupNotificationsForRef(failedRef);
			userRepository.deleteById(customer.getUserId());
		}
	}

	@Test
	void settlementUploadPublishesSettlementReceivedEventConsumedByReconciliation() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		String csv = "biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date\n"
				+ "BLR-EVT-" + suffix + ",PAY-NOPE-" + suffix + ",50.00,EGP,COMPLETED,2026-04-15\n";

		var uploaded = reconciliationService.uploadSettlementFile(
				"ELECTROCO",
				LocalDate.of(2026, 4, 15),
				"evt-set-" + suffix + ".csv",
				csv.getBytes(StandardCharsets.UTF_8),
				null
		);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			boolean consumed = auditLogRepository.findAll().stream()
					.anyMatch(a -> "SETTLEMENT_EVENT_CONSUMED".equals(a.getAction())
							&& uploaded.fileId().toString().equals(a.getEntityId()));
			assertThat(consumed).isTrue();
		});
	}

	@Test
	void invalidEventIsRejectedIntoDeadLetterQueue() {
		String markerId = "dlq-check-" + UUID.randomUUID();
		drainQueue(EventTopologyConstants.NOTIFICATIONS_DLQ);

		MessageProperties props = new MessageProperties();
		props.setMessageId(markerId);
		props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
		// Invalid JSON structure with missing required paymentReference / malformed type header triggers reject -> DLQ
		Message invalid = new Message("{\"corrupt\":true}".getBytes(StandardCharsets.UTF_8), props);
		rabbitTemplate.send(EventTopologyConstants.EVENTS_EXCHANGE, EventTopologyConstants.ROUTING_NOTIFICATION_REQUESTED, invalid);

		// Also send permanently invalid typed payload (blank paymentReference)
		String invalidTypedId = "dlq-typed-" + UUID.randomUUID();
		eventPublisher.publishNotificationRequested(new NotificationRequestedEvent(
				invalidTypedId,
				"   ",
				UUID.randomUUID(),
				"ElectroCo",
				new BigDecimal("10.00"),
				"EGP",
				PaymentLifecycleStatus.COMPLETED,
				null,
				Instant.now()
		));

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			Message dlqMsg = rabbitTemplate.receive(EventTopologyConstants.NOTIFICATIONS_DLQ, 2000);
			assertThat(dlqMsg).isNotNull();
		});

		drainQueue(EventTopologyConstants.NOTIFICATIONS_DLQ);
	}

	private void drainQueue(String queueName) {
		while (rabbitTemplate.receive(queueName, 100) != null) {
			// Clear leftover test messages
		}
	}

	private User createAndSaveCustomer(String suffix) {
		return transactionTemplate.execute(status -> {
			User u = new User();
			u.setFullName("Rmq User " + suffix);
			u.setEmail("rmq-" + suffix + "@paylink.mock.eg");
			u.setPhoneNumber("015" + String.format("%08d", Math.abs(suffix.hashCode() % 100_000_000)));
			u.setPasswordHash("encoded");
			u.setRole(Role.CUSTOMER);
			u.setStatus(AccountStatus.ACTIVE);
			u.setVerificationLevel(VerificationLevel.VERIFIED);
			return userRepository.saveAndFlush(u);
		});
	}

	private void cleanupNotificationsForRef(String paymentReference) {
		List<Notification> list = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(paymentReference);
		for (Notification n : list) {
			attemptRepository.deleteAll(attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(n.getNotificationId()));
		}
		notificationRepository.deleteAll(list);
	}
}
