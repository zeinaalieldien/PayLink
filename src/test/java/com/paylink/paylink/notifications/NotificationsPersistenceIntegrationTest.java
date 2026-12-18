package com.paylink.paylink.notifications;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.entity.BillerServiceOffering;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationAttemptResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.RetryBatchResponse;
import com.paylink.paylink.notifications.entity.Notification;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.event.PaymentStatusChangedEvent;
import com.paylink.paylink.notifications.repository.NotificationAttemptRepository;
import com.paylink.paylink.notifications.repository.NotificationRepository;
import com.paylink.paylink.notifications.service.NotificationService;
import com.paylink.paylink.payment.dto.PaymentDtos.CreatePaymentRequest;
import com.paylink.paylink.payment.dto.PaymentDtos.PaymentResponse;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.repository.PaymentAttemptRepository;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.payment.repository.PaymentStatusHistoryRepository;
import com.paylink.paylink.payment.service.PaymentProcessingService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.service.WalletService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * MySQL + Flyway (V12__notifications.sql, V13__notification_retries.sql) persistence,
 * retry recovery across restarts, and non-blocking payment integration test.
 */
@SpringBootTest
class NotificationsPersistenceIntegrationTest {

	@Autowired
	private NotificationService notificationService;

	@Autowired
	private NotificationRepository notificationRepository;

	@Autowired
	private NotificationAttemptRepository attemptRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private BillerRepository billerRepository;

	@Autowired
	private WalletService walletService;

	@Autowired
	private PaymentProcessingService paymentProcessingService;

	@Autowired
	private PaymentRepository paymentRepository;

	@Autowired
	private PaymentStatusHistoryRepository paymentHistoryRepository;

	@Autowired
	private PaymentAttemptRepository paymentAttemptRepository;

	@Autowired
	private ApplicationEventPublisher eventPublisher;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private EntityManager entityManager;

	@MockitoBean
	private BillerIntegrationGateway billerGateway;

	@Test
	@Transactional
	void persistsNotificationsAttemptsAndDeduplicatesRepeatedEventsInMySql() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createCustomer("notif-" + suffix, "notif-" + suffix + "@paylink.eg");

		PaymentStatusChangedEvent event = PaymentStatusChangedEvent.of(
				"PAY-IT-" + suffix,
				customer.getUserId(),
				"ElectroCo",
				new BigDecimal("215.00"),
				"EGP",
				PaymentLifecycleStatus.COMPLETED,
				null
		);

		NotificationDispatchSummary first = notificationService.notifyPaymentStatus(event);
		assertThat(first.createdCount()).isEqualTo(3);
		assertThat(first.skippedDuplicatesCount()).isZero();

		List<Notification> persisted = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(
				"PAY-IT-" + suffix
		);
		assertThat(persisted).hasSize(3);
		assertThat(persisted).allSatisfy(n -> {
			assertThat(n.getCustomerId()).isEqualTo(customer.getUserId());
			assertThat(n.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
			assertThat(n.getAttemptCount()).isEqualTo(1);
			assertThat(n.getRetryCount()).isZero();
			assertThat(n.getCreatedAt()).isNotNull();
			assertThat(n.getLastAttemptAt()).isNotNull();
			assertThat(n.getDeliveredAt()).isNotNull();
			assertThat(n.getNotificationType()).isEqualTo(NotificationType.PAYMENT_COMPLETED);
			assertThat(attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(n.getNotificationId())).hasSize(1);
		});

		NotificationDispatchSummary duplicate = notificationService.notifyPaymentStatus(event);
		assertThat(duplicate.createdCount()).isZero();
		assertThat(duplicate.skippedDuplicatesCount()).isEqualTo(3);
		assertThat(notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc("PAY-IT-" + suffix)).hasSize(3);
	}

	@Test
	void applicationRestartRecoveryProcessesPendingAndRetryScheduledToUndeliveredInMySql() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = transactionTemplate.execute(status ->
				createCustomer("rst-" + suffix, "rst-" + suffix + "@fail.mock.eg")
		);
		String pendingRef = "PAY-RST-PEND-" + suffix;
		String retryRef = "PAY-RST-RET-" + suffix;

		try {
			// 1. Simulate a PENDING notification persisted before an application restart
			UUID pendingId = transactionTemplate.execute(status -> {
				Notification pending = new Notification();
				pending.setPaymentReference(pendingRef);
				pending.setCustomerId(customer.getUserId());
				pending.setChannel(NotificationChannel.SMS);
				pending.setNotificationType(NotificationType.PAYMENT_COMPLETED);
				pending.setTemplateCode("PAYMENT_COMPLETED_V1");
				pending.setRecipient(customer.getPhoneNumber());
				pending.setSubject("PayLink Payment Confirmed - " + pendingRef);
				pending.setMessageBody("Completed after restart recovery");
				pending.setStatus(NotificationStatus.PENDING);
				pending.setAttemptCount(0);
				pending.setRetryCount(0);
				pending.setMaxRetries(3);
				pending.setMaxAttempts(4);
				return notificationRepository.saveAndFlush(pending).getNotificationId();
			});

			// 2. Persist a failing EMAIL notification -> initial attempt fails -> RETRY_SCHEDULED
			NotificationResponse initialEmail = notificationService.notifyPaymentStatus(
					new PaymentStatusChangedEvent(
							retryRef, customer.getUserId(), null, null, null,
							"ElectroCo", new BigDecimal("99.00"), "EGP",
							PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.EMAIL), Instant.now()
					)
			).notifications().getFirst();
			assertThat(initialEmail.status()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);

			// Simulate cleared persistence context (fresh JVM/app restart) and due retry timestamps
			entityManager.clear();
			for (int i = 1; i <= 3; i++) {
				transactionTemplate.executeWithoutResult(status -> {
					Notification n = notificationRepository.findById(initialEmail.notificationId()).orElseThrow();
					n.setNextRetryAt(Instant.now().minusSeconds(5));
					notificationRepository.saveAndFlush(n);
				});
				entityManager.clear();
				notificationService.retryDueNotifications();
			}

			Notification recoveredPending = notificationRepository.findById(pendingId).orElseThrow();
			assertThat(recoveredPending.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
			assertThat(recoveredPending.getAttemptCount()).isEqualTo(1);
			assertThat(recoveredPending.getRetryCount()).isZero();

			Notification exhaustedEmail = notificationRepository.findById(initialEmail.notificationId()).orElseThrow();
			assertThat(exhaustedEmail.getStatus()).isEqualTo(NotificationStatus.UNDELIVERED);
			assertThat(exhaustedEmail.getAttemptCount()).isEqualTo(4);
			assertThat(exhaustedEmail.getRetryCount()).isEqualTo(3);
			assertThat(exhaustedEmail.getNextRetryAt()).isNull();

			List<NotificationAttemptResponse> attempts = notificationService.getNotificationAttempts(exhaustedEmail.getNotificationId());
			assertThat(attempts).hasSize(4);
			assertThat(attempts).extracting(NotificationAttemptResponse::attemptNumber).containsExactly(1, 2, 3, 4);
		} finally {
			cleanupNotificationsForRef(pendingRef);
			cleanupNotificationsForRef(retryRef);
			userRepository.deleteById(customer.getUserId());
		}
	}

	@Test
	void transactionalEventListenerFiresAfterCommitAndSkipsOnRollback() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = transactionTemplate.execute(status ->
				createCustomer("evt-" + suffix, "evt-" + suffix + "@paylink.eg")
		);
		String rolledBackRef = "PAY-RB-" + suffix;
		String committedRef = "PAY-CM-" + suffix;
		String bridgedRef = "PAY-BRG-" + suffix;

		try {
			transactionTemplate.executeWithoutResult(status -> {
				eventPublisher.publishEvent(PaymentStatusChangedEvent.of(
						rolledBackRef,
						customer.getUserId(),
						"AquaCo",
						new BigDecimal("50.00"),
						"EGP",
						PaymentLifecycleStatus.FAILED,
						"Timeout"
				));
				status.setRollbackOnly();
			});

			assertThat(notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(rolledBackRef)).isEmpty();

			transactionTemplate.executeWithoutResult(status -> eventPublisher.publishEvent(PaymentStatusChangedEvent.of(
					committedRef,
					customer.getUserId(),
					"AquaCo",
					new BigDecimal("50.00"),
					"EGP",
					PaymentLifecycleStatus.FAILED,
					"Insufficient biller account"
			)));

			List<Notification> committed = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(committedRef);
			assertThat(committed).hasSize(3);
			assertThat(committed).extracting(Notification::getChannel)
					.containsExactlyInAnyOrder(NotificationChannel.SMS, NotificationChannel.EMAIL, NotificationChannel.PUSH);

			transactionTemplate.executeWithoutResult(status -> eventPublisher.publishEvent(
					new com.paylink.paylink.payment.event.PaymentStatusChangedEvent(
							null,
							bridgedRef,
							customer.getUserId(),
							PaymentStatus.SENT_TO_BILLER,
							PaymentStatus.COMPLETED,
							new BigDecimal("102.50"),
							"BILLER-BRG-1",
							"Biller confirmed payment completed",
							Instant.now()
					)
			));

			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				List<Notification> bridged = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(bridgedRef);
				assertThat(bridged).hasSize(3);
				assertThat(bridged).allSatisfy(n -> {
					assertThat(n.getNotificationType()).isEqualTo(NotificationType.PAYMENT_COMPLETED);
					assertThat(n.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
				});
			});
		} finally {
			cleanupNotificationsForRef(bridgedRef);
			cleanupNotificationsForRef(committedRef);
			userRepository.deleteById(customer.getUserId());
		}
	}

	@Test
	void paymentCompletionIsNotBlockedWhenNotificationChannelFailsAndSchedulesRetry() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = transactionTemplate.execute(status -> {
			User u = createCustomer("nb-" + suffix, "nb-" + suffix + "@fail.mock.eg");
			u.setVerificationLevel(VerificationLevel.VERIFIED);
			return userRepository.saveAndFlush(u);
		});
		String paymentRef = null;

		try {
			walletService.topUpCustomer(
					customer.getUserId(),
					new TopUpRequest(new BigDecimal("500.00"), "TOPUP-NB-" + suffix),
					"nb-topup-" + suffix
			);
			UUID[] ids = transactionTemplate.execute(status -> {
				Biller electroCo = billerRepository.findByCodeIgnoreCase("ELECTROCO").orElseThrow();
				BillerServiceOffering elecService = electroCo.getServices().getFirst();
				return new UUID[]{electroCo.getBillerId(), elecService.getServiceId()};
			});

			when(billerGateway.submitPayment(any()))
					.thenReturn(BillerPaymentResult.succeeded("EXT-NB-" + suffix, "Paid"));

			PaymentResponse payment = paymentProcessingService.processPayment(
					customer.getUserId(),
					new CreatePaymentRequest(
							ids[0],
							ids[1],
							new BigDecimal("100.00"),
							null,
							Map.of("meterNumber", "12345678")
					),
					"nb-pay-" + suffix
			);
			paymentRef = payment.paymentReference();
			String finalPaymentRef = paymentRef;

			// Payment completed cleanly without waiting for retries despite EMAIL provider failure
			assertThat(payment.status()).isEqualTo(PaymentStatus.COMPLETED);

			await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				List<Notification> notifs = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(finalPaymentRef);
				assertThat(notifs).hasSize(3);

				Notification emailNotif = notifs.stream()
						.filter(n -> n.getChannel() == NotificationChannel.EMAIL)
						.findFirst()
						.orElseThrow();
				assertThat(emailNotif.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
				assertThat(emailNotif.getAttemptCount()).isEqualTo(1);
				assertThat(emailNotif.getRetryCount()).isZero();
				assertThat(emailNotif.getNextRetryAt()).isNotNull();

				assertThat(notifs.stream().filter(n -> n.getChannel() == NotificationChannel.SMS).findFirst().orElseThrow().getStatus())
						.isEqualTo(NotificationStatus.DELIVERED);
				assertThat(notifs.stream().filter(n -> n.getChannel() == NotificationChannel.PUSH).findFirst().orElseThrow().getStatus())
						.isEqualTo(NotificationStatus.DELIVERED);
			});
		} finally {
			if (paymentRef != null) {
				cleanupNotificationsForRef(paymentRef);
			}
			// Keep DB clean only for notifications created; payment & wallet rows are isolated by random suffix
		}
	}

	private void cleanupNotificationsForRef(String paymentReference) {
		List<Notification> list = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(paymentReference);
		for (Notification n : list) {
			attemptRepository.deleteAll(attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(n.getNotificationId()));
		}
		notificationRepository.deleteAll(list);
	}

	private User createCustomer(String prefix, String email) {
		User user = new User();
		user.setFullName(prefix);
		user.setEmail(email);
		user.setPhoneNumber("015" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		user.setPasswordHash("encoded-pw");
		user.setRole(Role.CUSTOMER);
		user.setStatus(AccountStatus.ACTIVE);
		user.setVerificationLevel(VerificationLevel.BASIC);
		return userRepository.saveAndFlush(user);
	}
}
